package io.github.mateof.couto.data

import org.json.JSONObject

fun Storage.suspendedApps(): StoredFile<Set<String>> =
    file("suspended.json", Format({ JSONObject().put("apps", it.toJsonStrings()) }, { it.required("apps") }))

private fun JSONObject.required(key: String): Set<String> {
    getJSONArray(key)
    return strings(key)
}
