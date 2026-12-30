package io.github.mateof.couto.trebello

import org.json.JSONException
import org.json.JSONObject

private const val INVITE_VERSION = 1

data class Invite(val url: String, val code: String)

fun readInvite(scanned: String): Invite? = try {
    val json = JSONObject(scanned)
    Invite(json.getString("url"), json.getString("code")).takeIf { json.getInt("v") == INVITE_VERSION }
} catch (_: JSONException) {
    null
}

object PairingCode {
    private const val UNAMBIGUOUS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 10

    fun normalize(typed: String): String? = typed.uppercase()
        .filterNot { it.isWhitespace() || it == '-' }
        .takeIf { code -> code.length == LENGTH && code.all { it in UNAMBIGUOUS } }
}
