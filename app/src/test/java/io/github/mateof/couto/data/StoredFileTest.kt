package io.github.mateof.couto.data

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoredFileTest {
    private val test = TestStorage()

    private fun Storage.words(hasBackup: Boolean = false) =
        file("words.json", { JSONObject().put("word", it) }, { it.getString("word") }, hasBackup)

    @Test
    fun `a file that was never written is missing and not damaged`() {
        assertEquals(Stored.Missing, test.open().words().read())
    }

    @Test
    fun `an empty cut or meaningless file is reported once and set aside instead of thrown`() {
        listOf("", "{\"word\":\"a", "null", "{}").forEach { content ->
            test.damage("words.json", test.main, content = content)
            val storage = test.open()

            assertEquals(content, Stored.Damaged, storage.words().read())
            assertEquals(listOf(DamagedFile("words.json", wasRecovered = false)), storage.takeDamagedFiles())
            assertEquals(content, File(test.main, "words.json.damaged").readText())
            assertEquals(Stored.Missing, storage.words().read())
        }
    }

    @Test
    fun `either damaged copy is repaired from the other one`() {
        listOf(test.main, test.backup).forEach { directory ->
            test.open().words(hasBackup = true).save("kept")
            test.damage("words.json", directory)
            val storage = test.open()

            assertEquals(Stored.Valid("kept"), storage.words(hasBackup = true).read())
            assertEquals(listOf(DamagedFile("words.json", wasRecovered = true)), storage.takeDamagedFiles())
            assertEquals("{\"word\":\"kept\"}", File(directory, "words.json").readText())
        }
    }

    @Test
    fun `a full disk keeps the good file and the change in memory until it can be saved`() {
        val storage = test.open()
        val words = storage.words(hasBackup = true)
        words.save("old")
        test.disk.isFull = true

        assertFalse(words.save("new"))
        assertEquals(Stored.Valid("new"), words.read())
        assertTrue(storage.hasUnsavedChanges.value)
        assertEquals(Stored.Valid("old"), test.open().words(hasBackup = true).read())

        test.disk.isFull = false
        storage.saveUnsaved()

        assertFalse(storage.hasUnsavedChanges.value)
        assertEquals(Stored.Valid("new"), test.open().words(hasBackup = true).read())
    }

    @Test
    fun `the reserve is deleted to make room and created again later`() {
        val storage = test.open()
        storage.saveUnsaved()
        val reserve = File(test.main, "reserve")
        assertTrue(reserve.length() > 0)
        val words = Storage(test.main, test.backup, DiskFullWhile(reserve::exists)).words()

        assertTrue(words.save("fits"))
        assertFalse(reserve.exists())

        storage.saveUnsaved()
        assertTrue(reserve.exists())
    }

    @Test
    fun `clearing leaves no copy and no damaged remains`() {
        val storage = test.open()
        val words = storage.words(hasBackup = true)
        words.save("secret")
        test.damage("words.json", test.main)
        words.read()
        storage.saveUnsaved()

        storage.clear()

        assertEquals(emptyList<String>(), (test.main.list()!! + test.backup.list()!!).toList())
    }
}

private class DiskFullWhile(private val isFull: () -> Boolean) : Disk {
    private val disk = TestDisk()

    override fun write(file: File, content: ByteArray) {
        disk.isFull = isFull()
        disk.write(file, content)
    }

    override fun freeBytes(directory: File): Long = 0
}
