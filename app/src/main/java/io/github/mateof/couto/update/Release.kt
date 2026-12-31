package io.github.mateof.couto.update

import org.json.JSONException
import org.json.JSONObject

private const val RELEASES = "https://github.com/mateof/couto/releases"
private val versionFormat = Regex("""\d{1,4}\.\d{1,3}\.\d{1,3}""")
private val sha256Format = Regex("[0-9a-f]{64}")

const val LATEST_RELEASE_URL = "$RELEASES/latest/download/update.json"

data class Release(val version: String, val versionCode: Long, val sha256: String) {
    val url: String
        get() = "$RELEASES/download/v$version/couto.apk"
}

fun releaseFrom(announcement: String): Release? = try {
    JSONObject(announcement).toAnnouncedRelease()
} catch (_: JSONException) {
    null
} catch (_: StackOverflowError) {
    null
}

private fun JSONObject.toAnnouncedRelease(): Release? {
    val version = (opt("version") as? String)?.takeIf(versionFormat::matches) ?: return null
    val versionCode = (opt("versionCode") as? Int)?.takeIf { it > 0 } ?: return null
    val sha256 = (opt("sha256") as? String)?.lowercase()?.takeIf(sha256Format::matches) ?: return null
    return Release(version, versionCode.toLong(), sha256).takeIf { it.url == opt("url") }
}
