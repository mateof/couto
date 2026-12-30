package io.github.mateof.couto.data

import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

fun <T : Any> JSONObject.getOrNull(key: String, read: JSONObject.(String) -> T): T? =
    if (isNull(key)) null else read(key)

fun <T : Any> JSONObject.getOr(key: String, default: T, read: JSONObject.(String) -> T): T = getOrNull(key, read) ?: default

fun JSONObject.strings(key: String): Set<String> =
    getOrNull(key, JSONObject::getJSONArray)?.let { array -> List(array.length(), array::getString).toSet() }.orEmpty()

fun JSONObject.objects(key: String): List<JSONObject> =
    getOrNull(key, JSONObject::getJSONArray)?.let { array -> List(array.length(), array::getJSONObject) }.orEmpty()

fun <T : Any> JSONObject.map(key: String, read: JSONObject.(String) -> T): Map<String, T> =
    getOrNull(key, JSONObject::getJSONObject)?.let { entries ->
        entries.keys().asSequence().associateWith { entries.read(it) }
    }.orEmpty()

fun JSONObject.duration(key: String): Duration = Duration.ofMillis(getLong(key))

fun JSONObject.instant(key: String): Instant = Instant.ofEpochMilli(getLong(key))

fun Collection<String>.toJsonStrings() = JSONArray(this)

fun Map<String, Duration>.toJsonMillis() = JSONObject(mapValues { it.value.toMillis() })
