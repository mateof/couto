package io.github.mateof.couto.trebello

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

class Misunderstood(val field: String) : Exception(field)

fun JSONObject.sectionOrNull(key: String): JSONObject? =
    if (isNull(key)) null else opt(key) as? JSONObject ?: throw Misunderstood(key)

fun JSONObject.section(key: String): JSONObject = sectionOrNull(key) ?: throw Misunderstood(key)

fun JSONObject.textOrNull(key: String): String? =
    if (isNull(key)) null else (opt(key) as? String ?: throw Misunderstood(key)).takeUnless(String::isBlank)

fun JSONObject.text(key: String): String = textOrNull(key) ?: throw Misunderstood(key)

fun JSONObject.wholeOrNull(key: String, range: LongRange = 0..Long.MAX_VALUE): Long? =
    if (isNull(key)) null else asWhole(key, opt(key), range)

fun asWhole(key: String, value: Any?, range: LongRange): Long {
    val number = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw Misunderstood(key)
    }
    return if (number in range) number else throw Misunderstood(key)
}

fun JSONObject.momentOrNull(key: String): Instant? = wholeOrNull(key)?.let(Instant::ofEpochMilli)

fun JSONObject.list(key: String): List<Any?> {
    val array = opt(key) as? JSONArray ?: throw Misunderstood(key)
    return List(array.length(), array::opt)
}

fun <T : Any> JSONObject.choice(key: String, choices: Map<String, T>): T = choices[text(key)] ?: throw Misunderstood(key)
