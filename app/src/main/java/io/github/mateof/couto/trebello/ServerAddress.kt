package io.github.mateof.couto.trebello

import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException

private const val HTTPS = "https"
private const val HTTP = "http"
private const val UNIQUE_LOCAL_MASK = 0xFE
private const val UNIQUE_LOCAL_PREFIX = 0xFC
private val ports = 1..65535
private val ipv4 = Regex("""(0|[1-9]\d{0,2})(\.(0|[1-9]\d{0,2})){3}""")

@JvmInline
value class ServerAddress private constructor(val origin: String) {
    val isEncrypted: Boolean
        get() = origin.startsWith("$HTTPS://")

    val host: String
        get() = origin.substringAfter("://")

    companion object {
        fun parse(typed: String): AddressResult {
            val text = typed.trim()
            val uri = try {
                URI(if ("://" in text) text else "$HTTPS://$text")
            } catch (_: URISyntaxException) {
                return AddressResult.Malformed
            }
            val scheme = uri.scheme.lowercase()
            val host = uri.host?.lowercase()
            val hasValidPort = uri.port == -1 || uri.port in ports
            if (host == null || uri.rawUserInfo != null || !hasValidPort) return AddressResult.Malformed
            return when {
                scheme == HTTPS -> valid(scheme, host, uri.port)
                scheme != HTTP -> AddressResult.Malformed
                isPrivate(host) -> valid(scheme, host, uri.port)
                else -> AddressResult.NotEncrypted
            }
        }

        private fun valid(scheme: String, host: String, port: Int) =
            AddressResult.Valid(ServerAddress(if (port == -1) "$scheme://$host" else "$scheme://$host:$port"))

        private fun isPrivate(host: String): Boolean {
            val isLiteral = host.startsWith("[") || (ipv4.matches(host) && host.split(".").all { it.toInt() <= 255 })
            if (!isLiteral) return false
            val address = InetAddress.getByName(host.removeSurrounding("[", "]"))
            val isUniqueLocal = address.address.size == 16 &&
                address.address[0].toInt() and UNIQUE_LOCAL_MASK == UNIQUE_LOCAL_PREFIX
            return address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress || isUniqueLocal
        }
    }
}

sealed interface AddressResult {
    data class Valid(val address: ServerAddress) : AddressResult
    data object Malformed : AddressResult
    data object NotEncrypted : AddressResult
}
