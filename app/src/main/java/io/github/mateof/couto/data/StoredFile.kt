package io.github.mateof.couto.data

import java.io.File
import org.json.JSONObject

sealed interface Stored<out T> {
    data object Missing : Stored<Nothing>
    data object Damaged : Stored<Nothing>
    data class Valid<T>(val value: T) : Stored<T>
}

fun <T : Any> Stored<T>.valueOrNull(): T? = (this as? Stored.Valid)?.value

class StoredFile<T : Any> internal constructor(
    private val name: String,
    private val copies: List<File>,
    private val encode: (T) -> JSONObject,
    private val decode: (JSONObject) -> T,
    private val storage: Storage,
) {
    @Volatile
    private var unsaved: T? = null

    val hasUnsavedChanges: Boolean
        get() = unsaved != null

    @Synchronized
    fun read(): Stored<T> {
        unsaved?.let { return Stored.Valid(it) }
        val existing = copies.filter(File::exists)
        if (existing.isEmpty()) return Stored.Missing
        val decoded = existing.associateWith(::decodeOrNull)
        val value = decoded.values.firstNotNullOfOrNull { it }
        val unreadable = decoded.filterValues { it == null }.keys
        unreadable.forEach(::setAside)
        if (unreadable.isNotEmpty()) storage.reportDamaged(DamagedFile(name, wasRecovered = value != null))
        if (value == null) return Stored.Damaged
        if (existing.size < copies.size || unreadable.isNotEmpty()) save(value)
        return Stored.Valid(value)
    }

    @Synchronized
    fun save(value: T): Boolean {
        val content = encode(value).toString().encodeToByteArray()
        val isMainSaved = storage.tryToWrite(copies.first(), content)
        val areAllSaved = isMainSaved && copies.drop(1).all { storage.tryToWrite(it, content) }
        unsaved = value.takeUnless { areAllSaved }
        storage.updateUnsaved()
        return isMainSaved
    }

    @Synchronized
    fun saveUnsaved() {
        unsaved?.let(::save)
    }

    @Synchronized
    fun delete() {
        unsaved = null
        copies.flatMap { listOf(it, damagedCopy(it)) }.forEach(File::delete)
    }

    private fun decodeOrNull(file: File): T? = try {
        decode(JSONObject(file.readBytes().decodeToString()))
    } catch (_: Exception) {
        null
    }

    private fun setAside(file: File) {
        val aside = damagedCopy(file)
        aside.delete()
        file.renameTo(aside)
    }

    private fun damagedCopy(file: File) = File(file.path + ".damaged")
}
