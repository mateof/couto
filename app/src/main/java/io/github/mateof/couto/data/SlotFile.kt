package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32

class SlotFile(val file: File, private val slotBytes: Int, private val disk: Disk) {
    val totalBytes = slotBytes * SLOTS

    fun read(): ByteArray? = newest()?.content

    @Throws(IOException::class)
    fun write(content: ByteArray) {
        if (content.size > slotBytes - HEADER_BYTES) throw IOException("${file.name} does not fit in its slot")
        val current = if (file.exists()) newest() else null
        if (file.length() != totalBytes.toLong()) return replaceWith((current?.sequence ?: 0) + 1, content)
        val target = if (current?.index == 0) 1 else 0
        disk.overwrite(file, target.toLong() * slotBytes, slot((current?.sequence ?: 0) + 1, content))
    }

    @Throws(IOException::class)
    fun eraseOlder() {
        val current = if (file.exists()) newest() else null
        if (current != null) replaceWith(current.sequence, current.content)
    }

    private fun replaceWith(sequence: Long, content: ByteArray) {
        val first = slot(sequence, content)
        disk.replace(file, first + ByteArray(totalBytes - first.size) { FILLER })
    }

    private fun newest(): Slot? {
        val bytes = file.readBytes()
        return (0 until SLOTS)
            .mapNotNull { decode(it, bytes.sliceArray(minOf(it * slotBytes, bytes.size) until minOf((it + 1) * slotBytes, bytes.size))) }
            .maxByOrNull { it.sequence }
    }

    private fun slot(sequence: Long, content: ByteArray): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES + content.size)
            .putLong(sequence)
            .putInt(content.size)
            .putLong(checksum(sequence, content))
            .put(content)
            .array()

    private fun decode(index: Int, bytes: ByteArray): Slot? {
        if (bytes.size < HEADER_BYTES) return null
        val buffer = ByteBuffer.wrap(bytes)
        val sequence = buffer.getLong()
        val size = buffer.getInt()
        val checksum = buffer.getLong()
        if (size !in 0..buffer.remaining()) return null
        val content = ByteArray(size).also(buffer::get)
        return Slot(index, sequence, content).takeIf { checksum(sequence, content) == checksum }
    }

    private fun checksum(sequence: Long, content: ByteArray): Long = CRC32().run {
        update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(sequence).array())
        update(content)
        value
    }

    private class Slot(val index: Int, val sequence: Long, val content: ByteArray)

    private companion object {
        const val SLOTS = 2
        const val HEADER_BYTES = 20
        const val FILLER: Byte = 0x55
    }
}
