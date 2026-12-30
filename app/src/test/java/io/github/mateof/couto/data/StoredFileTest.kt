package io.github.mateof.couto.data

import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.VisibleApps
import io.github.mateof.couto.security.BootTime
import io.github.mateof.couto.security.PinVault
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoredFileTest {
    private val test = TestStorage()

    private val format = Format<String>({ JSONObject().put("word", it) }, { it.getString("word") })
    private val secondFormat = Format(format.encode, format.decode, listOf { old -> old.put("word", old.getString("text")) })

    private fun Storage.words(hasBackup: Boolean = false) =
        file("words.json", format, hasBackup)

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
            assertEquals("kept", JSONObject(File(directory, "words.json").readText()).getString("word"))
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
    fun `a file without version is the first one and goes through every migration`() {
        test.damage("words.json", test.main, content = "{\"text\":\"old\"}")

        assertEquals(Stored.Valid("old"), test.open().file("words.json", secondFormat).read())
    }

    @Test
    fun `a saved file carries its version so it is not migrated twice`() {
        test.open().file("words.json", secondFormat).save("new")

        assertEquals(2, JSONObject(File(test.main, "words.json").readText()).getInt("version"))
        assertEquals(Stored.Valid("new"), test.open().file("words.json", secondFormat).read())
    }

    @Test
    fun `a file from a newer version is read but never written nor set aside`() {
        listOf("{\"version\":9,\"word\":\"kept\"}" to "kept", "{\"version\":9,\"phrase\":\"kept\"}" to null).forEach { (content, readable) ->
            test.damage("words.json", test.main, test.backup, content = content)
            val storage = test.open()
            val words = storage.words(hasBackup = true)

            assertEquals(Stored.Newer(readable), words.read())
            assertFalse(words.save("changed"))
            storage.saveUnsaved()

            assertEquals(Stored.Newer("changed"), words.read())
            assertTrue(storage.hasNewerData.value)
            assertFalse(storage.hasUnsavedChanges.value)
            assertEquals(emptyList<DamagedFile>(), storage.takeDamagedFiles())
            listOf(test.main, test.backup).forEach { assertEquals(content, File(it, "words.json").readText()) }
        }
    }

    @Test
    fun `saving before reading does not overwrite a newer file either`() {
        val content = "{\"version\":9,\"word\":\"kept\"}"
        test.damage("words.json", test.main, content = content)

        assertFalse(test.open().words().save("changed"))
        assertEquals(content, File(test.main, "words.json").readText())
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
    fun `clearing deletes the PIN and every file not opened yet and leaves the files of others`() {
        val vault = PinVault(test.open(), { BootTime(1, Duration.ZERO, Instant.EPOCH) }, {})
        vault.save("482913", "ABCD-EFGH-JKMN-PQRS")
        test.open().usageFile().save(UsageRecord(DailyUsage(LocalDate.EPOCH), VisibleApps(), true, 0, 0, 1))
        test.damage("notices.json.damaged", test.main)
        test.damage("state.json.new", test.main, test.backup)
        test.damage("profileInstalled", test.main)

        test.open().clear()

        assertEquals(listOf("profileInstalled"), (test.main.list()!! + test.backup.list()!!).toList())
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

    override fun overwrite(file: File, position: Long, content: ByteArray) = disk.overwrite(file, position, content)

    override fun freeBytes(directory: File): Long = 0
}
