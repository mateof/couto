package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DamagedFile(val name: String, val wasRecovered: Boolean)

class Storage(
    private val directory: File,
    private val backupDirectory: File,
    private val disk: Disk = SyncedDisk,
) {
    private val reserve = File(directory, "reserve")
    private val files = mutableListOf<StoredFile<*>>()
    private val damaged = mutableListOf<DamagedFile>()
    private val unsaved = MutableStateFlow(false)
    private val newer = MutableStateFlow(false)

    val hasNewerData: StateFlow<Boolean> = newer.asStateFlow()
    val hasUnsavedChanges: StateFlow<Boolean> = unsaved.asStateFlow()

    val hasRoom: Boolean
        get() = disk.freeBytes(directory) >= FREE_BYTES_TO_RESERVE

    @Synchronized
    fun <T : Any> file(name: String, format: Format<T>, hasBackup: Boolean = false, usesReserve: Boolean = true): StoredFile<T> {
        val copies = listOfNotNull(File(directory, name), File(backupDirectory, name).takeIf { hasBackup })
        return register(name, copies.map { ReplacedFile(it, this, usesReserve) }, format)
    }

    @Synchronized
    fun <T : Any> overwrittenFile(name: String, format: Format<T>, slotBytes: Int): StoredFile<T> {
        val slots = SlotFile(File(directory, "$name.slots"), slotBytes, disk)
        return register(name, listOf(OverwrittenFile(slots, ReplacedFile(File(directory, name), this), this)), format)
    }

    fun saveUnsaved() {
        knownFiles().forEach(StoredFile<*>::saveUnsaved)
        updateUnsaved()
        if (!unsaved.value) restoreReserve()
    }

    @Synchronized
    fun takeDamagedFiles(): List<DamagedFile> = damaged.toList().also { damaged.clear() }

    fun clear() {
        knownFiles().forEach(StoredFile<*>::delete)
        listOf(directory, backupDirectory)
            .flatMap { it.listFiles().orEmpty().toList() }
            .filter { ".json" in it.name }
            .forEach(File::delete)
        reserve.delete()
        newer.value = false
        updateUnsaved()
    }

    @Synchronized
    internal fun reportDamaged(file: DamagedFile) {
        damaged += file
    }

    internal fun reportNewer() {
        newer.value = true
    }

    internal fun tryToReplace(file: File, content: ByteArray, usesReserve: Boolean): Boolean {
        val write = { disk.replace(file, content) }
        return if (usesReserve) tryToWrite(content.size, write) else tryWithoutReserve(write)
    }

    internal fun tryToWrite(bytes: Int, write: () -> Unit): Boolean =
        tryWithoutReserve(write) || (reserve.length() >= bytes && reserve.delete() && tryWithoutReserve(write))

    internal fun updateUnsaved() {
        unsaved.value = knownFiles().any { it.hasUnsavedChanges }
    }

    @Synchronized
    private fun knownFiles() = files.toList()

    private fun <T : Any> register(name: String, copies: List<Medium>, format: Format<T>): StoredFile<T> =
        StoredFile(name, copies, format, this).also(files::add)

    internal fun tryWithoutReserve(write: () -> Unit): Boolean = try {
        write()
        true
    } catch (_: IOException) {
        false
    }

    private fun restoreReserve() {
        if (reserve.length() >= RESERVED_BYTES || !hasRoom) return
        tryWithoutReserve { disk.replace(reserve, ByteArray(RESERVED_BYTES) { it.toByte() }) }
    }

    private companion object {
        const val RESERVED_BYTES = 1536 * 1024
        const val FREE_BYTES_TO_RESERVE = 16L * 1024 * 1024
    }
}
