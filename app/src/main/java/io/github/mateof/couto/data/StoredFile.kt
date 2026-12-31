package io.github.mateof.couto.data

import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

sealed interface Stored<out T> {
    data object Missing : Stored<Nothing>
    data object Damaged : Stored<Nothing>
    data class Valid<T>(val value: T) : Stored<T>
    data class Newer<T>(val readable: T?) : Stored<T>
}

fun <T : Any> Stored<T>.valueOrNull(): T? = when (this) {
    is Stored.Valid -> value
    is Stored.Newer -> readable
    Stored.Missing, Stored.Damaged -> null
}

class Format<T : Any>(
    val encode: (T) -> JSONObject,
    val decode: (JSONObject) -> T,
    val migrations: List<(JSONObject) -> JSONObject> = emptyList(),
) {
    val version = migrations.size + 1
}

class StoredFile<T : Any> internal constructor(
    private val name: String,
    private val copies: List<Medium>,
    private val format: Format<T>,
    private val storage: Storage,
) {
    @Volatile
    private var unsaved: T? = null

    @Volatile
    private var isNewer = false
    private var isInspected = false

    val hasUnsavedChanges: Boolean
        get() = unsaved != null && !isNewer

    val exists: Boolean
        get() = copies.any(Medium::exists)

    @Synchronized
    fun read(): Stored<T> {
        unsaved?.let { return if (isNewer) Stored.Newer(it) else Stored.Valid(it) }
        val existing = copies.filter(Medium::exists)
        isInspected = true
        if (existing.isEmpty()) return Stored.Missing
        val decoded = existing.associateWith(::decode)
        decoded.values.filterIsInstance<Stored.Newer<T>>().firstOrNull()?.let { return keepNewer(it) }
        val valid = decoded.values.filterIsInstance<Stored.Valid<T>>().firstOrNull()
        val unreadable = decoded.filterValues { it is Stored.Damaged }.keys
        unreadable.forEach(Medium::setAside)
        if (unreadable.isNotEmpty()) storage.reportDamaged(DamagedFile(name, wasRecovered = valid != null))
        if (valid == null) return Stored.Damaged
        if (existing.size < copies.size || unreadable.isNotEmpty()) save(valid.value)
        return valid
    }

    @Synchronized
    fun save(value: T): Boolean {
        if (!isInspected) read()
        if (isNewer) {
            unsaved = value
            return false
        }
        val content = format.encode(value).put(VERSION, format.version).toString().encodeToByteArray()
        val isMainSaved = copies.first().write(content)
        val areAllSaved = isMainSaved && copies.drop(1).all { it.write(content) }
        unsaved = value.takeUnless { areAllSaved }
        storage.updateUnsaved()
        return isMainSaved
    }

    @Synchronized
    fun saveUnsaved() {
        if (!isNewer) unsaved?.let(::save)
    }

    @Synchronized
    fun eraseOlder() = copies.forEach(Medium::eraseOlder)

    @Synchronized
    fun delete() {
        unsaved = null
        isNewer = false
        copies.forEach(Medium::delete)
    }

    private fun keepNewer(stored: Stored.Newer<T>): Stored<T> {
        isNewer = true
        unsaved = stored.readable
        storage.reportNewer()
        return stored
    }

    private fun decode(medium: Medium): Stored<T> {
        val json = try {
            JSONObject(medium.read()?.decodeToString() ?: return Stored.Damaged)
        } catch (_: IOException) {
            return Stored.Damaged
        } catch (_: JSONException) {
            return Stored.Damaged
        }
        val version = json.optInt(VERSION, FIRST_VERSION)
        if (version > format.version) return Stored.Newer(decodeOrNull(json))
        if (version < FIRST_VERSION) return Stored.Damaged
        val migrate = { format.migrations.drop(version - FIRST_VERSION).fold(json) { old, migration -> migration(old) } }
        return decodeOrNull(migrate)?.let { Stored.Valid(it) } ?: Stored.Damaged
    }

    private fun decodeOrNull(json: JSONObject): T? = decodeOrNull { json }

    private fun decodeOrNull(json: () -> JSONObject): T? = try {
        format.decode(json())
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val VERSION = "version"
        const val FIRST_VERSION = 1
    }
}
