package io.github.mateof.couto.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

interface Disk {
    @Throws(IOException::class)
    fun write(file: File, content: ByteArray)

    @Throws(IOException::class)
    fun overwrite(file: File, position: Long, content: ByteArray)

    fun freeBytes(directory: File): Long
}

object SyncedDisk : Disk {
    override fun write(file: File, content: ByteArray) {
        FileOutputStream(file).use {
            it.write(content)
            it.fd.sync()
        }
    }

    override fun overwrite(file: File, position: Long, content: ByteArray) {
        RandomAccessFile(file, "rw").use {
            it.seek(position)
            it.write(content)
            it.fd.sync()
        }
    }

    override fun freeBytes(directory: File): Long = directory.usableSpace
}

@Throws(IOException::class)
fun Disk.replace(file: File, content: ByteArray) {
    val replacement = File(file.path + ".new")
    try {
        write(replacement, content)
        Files.move(replacement.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (error: IOException) {
        replacement.delete()
        throw error
    }
}
