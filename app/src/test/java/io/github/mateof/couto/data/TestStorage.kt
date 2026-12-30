package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files

class TestDisk : Disk {
    var isFull = false
    var fullFrom = ""
    var isReadOnly = false
    var cutAfterBytes: Int? = null
    var isCutAfterReplacing = false
    var room: () -> Long = { Long.MAX_VALUE }

    override fun write(file: File, content: ByteArray) {
        if (isReadOnly) throw IOException("Read-only file system")
        if (isFull && file.name.startsWith(fullFrom)) {
            file.writeBytes(content.copyOf(content.size / 2))
            throw IOException("No space left on device")
        }
        if (content.size > room()) throw IOException("No space left on device")
        file.writeBytes(content)
    }

    override fun overwrite(file: File, position: Long, content: ByteArray) {
        if (isReadOnly) throw IOException("Read-only file system")
        if (isCutAfterReplacing) throw IOException("The phone was turned off")
        val written = cutAfterBytes?.let(content::copyOf) ?: content
        RandomAccessFile(file, "rw").use {
            it.seek(position)
            it.write(written)
        }
        if (cutAfterBytes != null) throw IOException("The phone was turned off")
    }

    override fun freeBytes(directory: File): Long = if (isFull) 0 else room()
}

class TestStorage {
    val main: File = Files.createTempDirectory("couto").toFile()
    val backup: File = Files.createTempDirectory("couto-backup").toFile()
    val disk = TestDisk()

    fun open() = Storage(main, backup, disk)

    fun fillDisk() {
        val total = usedBytes()
        disk.room = { total - usedBytes() }
    }

    private fun usedBytes() = listOf(main, backup).flatMap { it.walk().filter(File::isFile) }.sumOf { it.length() }

    fun install(format: String, vararg names: String) = names.forEach { name ->
        val content = checkNotNull(javaClass.getResource("/formats/$format/$name")).readBytes()
        val hasBackup = name in setOf("state.json", "pin.json", "recovery.json", "link.json")
        listOfNotNull(main, backup.takeIf { hasBackup }).forEach { File(it, name).writeBytes(content) }
    }

    fun damage(name: String, vararg directories: File, content: String = "{\"half\":") {
        directories.forEach { File(it, name).writeText(content) }
    }
}
