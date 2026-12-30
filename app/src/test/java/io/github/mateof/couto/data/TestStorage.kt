package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import java.nio.file.Files

class TestDisk : Disk {
    var isFull = false
    var fullFrom = ""

    override fun write(file: File, content: ByteArray) {
        if (isFull && file.name.startsWith(fullFrom)) {
            file.writeBytes(content.copyOf(content.size / 2))
            throw IOException("No space left on device")
        }
        file.writeBytes(content)
    }

    override fun freeBytes(directory: File): Long = if (isFull) 0 else Long.MAX_VALUE
}

class TestStorage {
    val main: File = Files.createTempDirectory("couto").toFile()
    val backup: File = Files.createTempDirectory("couto-backup").toFile()
    val disk = TestDisk()

    fun open() = Storage(main, backup, disk)

    fun damage(name: String, vararg directories: File, content: String = "{\"half\":") {
        directories.forEach { File(it, name).writeText(content) }
    }
}
