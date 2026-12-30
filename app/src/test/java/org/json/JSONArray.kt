package org.json

class JSONArray() {
    internal val items = mutableListOf<Any?>()

    constructor(values: Collection<*>) : this() {
        items.addAll(values)
    }

    fun length(): Int = items.size

    fun getString(index: Int): String = items[index].toString()

    fun getLong(index: Int): Long = (items[index] as? Number)?.toLong() ?: throw JSONException("No number at $index")

    fun getJSONObject(index: Int): JSONObject =
        items[index] as? JSONObject ?: throw JSONException("No object at $index")

    override fun toString(): String = items.joinToString(",", "[", "]", transform = ::encodeJson)
}
