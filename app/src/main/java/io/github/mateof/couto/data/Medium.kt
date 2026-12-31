package io.github.mateof.couto.data

import java.io.File
import java.io.IOException

internal interface Medium {
    fun exists(): Boolean

    @Throws(IOException::class)
    fun read(): ByteArray?

    fun write(content: ByteArray): Boolean

    fun eraseOlder() = Unit

    fun setAside()

    fun delete()
}

internal class ReplacedFile(private val file: File, private val storage: Storage, private val usesReserve: Boolean = true) : Medium {
    private val aside = File(file.path + ".damaged")

    override fun exists(): Boolean = file.exists()

    override fun read(): ByteArray = file.readBytes()

    override fun write(content: ByteArray): Boolean = storage.tryToReplace(file, content, usesReserve)

    override fun setAside() {
        aside.delete()
        file.renameTo(aside)
    }

    override fun delete() {
        file.delete()
        aside.delete()
    }
}

internal class OverwrittenFile(
    private val slots: SlotFile,
    private val replaced: ReplacedFile,
    private val storage: Storage,
) : Medium {
    override fun exists(): Boolean = slots.file.exists() || replaced.exists()

    override fun read(): ByteArray? = slots.takeIf { it.file.exists() }?.read() ?: replaced.takeIf { it.exists() }?.read()

    override fun write(content: ByteArray): Boolean {
        val isWritten = storage.tryToWrite(slots.totalBytes) { slots.write(content) }
        if (isWritten) replaced.delete()
        return isWritten
    }

    override fun eraseOlder() {
        storage.tryWithoutReserve(slots::eraseOlder)
    }

    override fun setAside() {
        if (replaced.exists()) replaced.setAside()
    }

    override fun delete() {
        slots.file.delete()
        replaced.delete()
    }
}
