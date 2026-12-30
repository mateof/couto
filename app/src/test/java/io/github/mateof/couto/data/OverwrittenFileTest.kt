package io.github.mateof.couto.data

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverwrittenFileTest {
    private val test = TestStorage()
    private val slots = File(test.main, "words.json.slots")
    private val old = File(test.main, "words.json")
    private val format = Format<String>({ JSONObject().put("word", it) }, { it.getString("word") })

    private fun Storage.words() = overwrittenFile("words.json", format, slotBytes = 64)

    @Test
    fun `the first write is complete as soon as the file exists`() {
        test.disk.isCutAfterReplacing = true

        assertTrue(test.open().words().save("first"))

        assertEquals(Stored.Valid("first"), test.open().words().read())
    }

    @Test
    fun `a new install cut before the first write has lost nothing`() {
        test.disk.isFull = true
        test.open().words().save("first")
        val storage = test.open()

        assertEquals(Stored.Missing, storage.words().read())
        assertEquals(emptyList<DamagedFile>(), storage.takeDamagedFiles())
    }

    @Test
    fun `without any valid slot the old file is read`() {
        test.damage("words.json", test.main, content = "{\"word\":\"old\"}")
        slots.writeBytes(ByteArray(128) { 0x55 })
        val storage = test.open()

        assertEquals(Stored.Valid("old"), storage.words().read())
        assertEquals(emptyList<DamagedFile>(), storage.takeDamagedFiles())
    }

    @Test
    fun `a valid slot wins over an old file that could not be deleted`() {
        test.open().words().save("new")
        test.damage("words.json", test.main, content = "{\"word\":\"old\"}")

        assertEquals(Stored.Valid("new"), test.open().words().read())
    }

    @Test
    fun `the old file is deleted once the new one is written`() {
        test.damage("words.json", test.main, content = "{\"word\":\"old\"}")

        assertTrue(test.open().words().save("new"))

        assertFalse(old.exists())
        assertEquals(Stored.Valid("new"), test.open().words().read())
    }

    @Test
    fun `when neither is valid it is damaged once`() {
        slots.writeBytes(ByteArray(128) { 0x55 })
        old.writeText("{")
        val storage = test.open()
        val words = storage.words()

        assertEquals(Stored.Damaged, words.read())
        words.save("again")

        assertEquals(1, storage.takeDamagedFiles().size)
        assertEquals(Stored.Valid("again"), test.open().words().read())
    }
}
