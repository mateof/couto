package io.github.mateof.couto.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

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

    val hasUnsavedChanges: StateFlow<Boolean> = unsaved.asStateFlow()

    @Synchronized
    fun <T : Any> file(
        name: String,
        encode: (T) -> JSONObject,
        decode: (JSONObject) -> T,
        hasBackup: Boolean = false,
    ): StoredFile<T> {
        val copies = listOfNotNull(File(directory, name), File(backupDirectory, name).takeIf { hasBackup })
        return StoredFile(name, copies, encode, decode, this).also(files::add)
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
        reserve.delete()
        updateUnsaved()
    }

    @Synchronized
    internal fun reportDamaged(file: DamagedFile) {
        damaged += file
    }

    internal fun tryToWrite(file: File, content: ByteArray): Boolean = tryOnce(file, content) || (reserve.delete() && tryOnce(file, content))

    internal fun updateUnsaved() {
        unsaved.value = knownFiles().any { it.hasUnsavedChanges }
    }

    @Synchronized
    private fun knownFiles() = files.toList()

    private fun tryOnce(file: File, content: ByteArray): Boolean = try {
        disk.replace(file, content)
        true
    } catch (_: IOException) {
        false
    }

    private fun restoreReserve() {
        if (reserve.exists() || disk.freeBytes(directory) < FREE_BYTES_TO_RESERVE) return
        tryOnce(reserve, ByteArray(RESERVED_BYTES) { it.toByte() })
    }

    private companion object {
        const val RESERVED_BYTES = 512 * 1024
        const val FREE_BYTES_TO_RESERVE = 16L * 1024 * 1024
    }
}
