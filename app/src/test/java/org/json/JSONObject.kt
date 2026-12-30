package org.json

class JSONObject() {
    internal val entries = linkedMapOf<String, Any?>()

    constructor(text: String) : this() {
        val parsed = JsonReader(text).readDocument() as? JSONObject ?: throw JSONException("Not an object")
        entries += parsed.entries
    }

    constructor(values: Map<*, *>) : this() {
        values.forEach { (key, value) -> entries[key.toString()] = value }
    }

    fun put(name: String, value: Any?): JSONObject = apply {
        if (value == null) entries.remove(name) else entries[name] = value
    }

    fun put(name: String, value: Boolean): JSONObject = put(name, value as Any)

    fun put(name: String, value: Int): JSONObject = put(name, value as Any)

    fun put(name: String, value: Long): JSONObject = put(name, value as Any)

    fun isNull(name: String): Boolean = entries[name] == null

    fun keys(): MutableIterator<String> = entries.keys.iterator()

    fun getString(name: String): String = required(name).toString()

    fun getBoolean(name: String): Boolean = required(name) as? Boolean ?: throw JSONException("$name is not a boolean")

    fun getLong(name: String): Long = (required(name) as? Number)?.toLong() ?: throw JSONException("$name is not a number")

    fun getInt(name: String): Int = getLong(name).toInt()

    fun getJSONObject(name: String): JSONObject = required(name) as? JSONObject ?: throw JSONException("$name is not an object")

    fun getJSONArray(name: String): JSONArray = required(name) as? JSONArray ?: throw JSONException("$name is not an array")

    override fun toString(): String =
        entries.entries.joinToString(",", "{", "}") { (key, value) -> "${encodeJson(key)}:${encodeJson(value)}" }

    private fun required(name: String): Any = entries[name] ?: throw JSONException("No value for $name")
}
