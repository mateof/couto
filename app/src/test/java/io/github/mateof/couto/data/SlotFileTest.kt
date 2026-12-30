package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SlotFileTest {
    private val test = TestStorage()
    private val file = File(test.main, "words.slots")
    private val slots = SlotFile(file, slotBytes = 64, disk = test.disk)

    private fun SlotFile.text() = read()?.decodeToString()

    @Test
    fun `the last content wins and the file keeps its size`() {
        listOf("one", "a longer second", "3").forEach {
            slots.write(it.encodeToByteArray())

            assertEquals(it, slots.text())
            assertEquals(128L, file.length())
        }
    }

    @Test
    fun `a write cut at any byte keeps the previous content`() {
        slots.write("first".encodeToByteArray())
        slots.write("second".encodeToByteArray())
        val before = file.readBytes()

        (0 until 25).forEach { bytes ->
            file.writeBytes(before)
            test.disk.cutAfterBytes = bytes
            assertThrows(IOException::class.java) { slots.write("third".encodeToByteArray()) }
            assertEquals("cut after $bytes bytes", "second", slots.text())
        }
    }

    @Test
    fun `with a full disk a file already created can still be written`() {
        slots.write("before".encodeToByteArray())
        test.disk.isFull = true

        slots.write("after".encodeToByteArray())

        assertEquals("after", slots.text())
    }

    @Test
    fun `content that does not fit is refused and the previous one stays`() {
        slots.write("small".encodeToByteArray())

        assertThrows(IOException::class.java) { slots.write(ByteArray(45)) }
        assertEquals("small", slots.text())
    }

    @Test
    fun `an empty or meaningless file has no content`() {
        listOf(ByteArray(0), ByteArray(10), ByteArray(128) { 0x55 }).forEach {
            file.writeBytes(it)
            assertNull(slots.text())
        }
    }
}
