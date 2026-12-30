package io.github.mateof.couto.trebello

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import org.json.JSONException
import org.json.JSONObject

private const val LARGEST_BODY_BYTES = 4 * 1024 * 1024

sealed interface Reply {
    data class Success(val body: JSONObject?, val etag: String?, val elapsedMillis: Long) : Reply
    data object Unchanged : Reply
    data object Revoked : Reply
    data class Refused(val status: Int, val error: String, val retryAfter: Duration?) : Reply
    data class Unexpected(val status: Int, val retryAfter: Duration?) : Reply
    data object NoConnection : Reply
}

data class PhoneDescription(val name: String, val model: String, val appVersion: String)

private class Request(
    val method: String,
    val path: String,
    val token: String? = null,
    val body: JSONObject? = null,
    val etag: String? = null,
    val readMillis: Int? = null,
)

private class Patience(val connectMillis: Int, val readMillis: Int, val totalMillis: Long)

class DeviceApi(private val elapsedMillis: () -> Long) {
    fun pair(server: ServerAddress, code: String, phone: PhoneDescription): Reply {
        val body = JSONObject()
            .put("code", code)
            .put("name", phone.name)
            .put("model", phone.model)
            .put("platform", "android")
            .put("appVersion", phone.appVersion)
        return send(server, Request("POST", "pair", body = body), patient, ::exchange)
    }

    fun state(servers: List<ServerAddress>, token: String, etag: String?): Reply =
        sendToFirst(servers, Request("GET", "state", token, etag = etag))

    fun batch(servers: List<ServerAddress>, token: String, body: JSONObject): Reply =
        sendToFirst(servers, Request("POST", "batch", token, body))

    fun events(
        servers: List<ServerAddress>,
        token: String,
        call: EventCall,
        onHeard: () -> Unit,
        onEvent: (ServerEvent) -> Unit,
        onClosed: () -> Unit,
    ): Reply = sendToFirst(servers, Request("GET", "events", token, readMillis = LONGEST_SILENCE_MILLIS)) { connection, _, patience ->
        val startedAt = elapsedMillis()
        call.opening(connection)
        connection.setRequestProperty("Accept", "text/event-stream")
        connection.setRequestProperty("Accept-Encoding", "identity")
        val isStream = connection.responseCode == HttpURLConnection.HTTP_OK
        call.checkOpen()
        try {
            if (isStream) listen(connection.inputStream.buffered(), onHeard, onEvent) else readReply(connection, startedAt, patience)
        } finally {
            onClosed()
        }
    }

    fun unpair(servers: List<ServerAddress>, token: String): Reply = sendToFirst(servers, Request("DELETE", "me", token, JSONObject()))

    private fun listen(events: InputStream, onHeard: () -> Unit, onEvent: (ServerEvent) -> Unit): Reply {
        var isRevoked = false
        events.readEvents(onHeard) { if (it == ServerEvent.REVOKED) isRevoked = true else onEvent(it) }
        return if (isRevoked) Reply.Revoked else Reply.NoConnection
    }

    private fun sendToFirst(
        servers: List<ServerAddress>,
        request: Request,
        exchange: (HttpURLConnection, Request, Patience) -> Reply = ::exchange,
    ): Reply {
        servers.dropLast(1).forEach { server ->
            val reply = send(server, request, brief, exchange)
            if (reply !is Reply.NoConnection && reply !is Reply.Unexpected) return reply
        }
        return send(servers.last(), request, patient, exchange)
    }

    private fun send(
        server: ServerAddress,
        request: Request,
        patience: Patience,
        exchange: (HttpURLConnection, Request, Patience) -> Reply,
    ): Reply = try {
        val connection = URL("${server.origin}/api/devices/v1/${request.path}").openConnection() as HttpURLConnection
        try {
            prepare(connection, request, patience)
            exchange(connection, request, patience)
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        Reply.NoConnection
    }

    private fun prepare(connection: HttpURLConnection, request: Request, patience: Patience) {
        connection.apply {
            requestMethod = request.method
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = patience.connectMillis
            readTimeout = request.readMillis ?: patience.readMillis
            setRequestProperty("Accept", "application/json")
            request.token?.let { setRequestProperty("Authorization", "Bearer $it") }
            request.etag?.let { setRequestProperty("If-None-Match", it) }
        }
    }

    private fun exchange(connection: HttpURLConnection, request: Request, patience: Patience): Reply {
        val startedAt = elapsedMillis()
        request.body?.let {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { output -> output.write(it.toString().encodeToByteArray()) }
        }
        return readReply(connection, startedAt, patience)
    }

    private fun readReply(connection: HttpURLConnection, startedAt: Long, patience: Patience): Reply {
        val status = connection.responseCode
        val answeredAt = elapsedMillis()
        val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()?.takeIf { it >= 0 }?.let(Duration::ofSeconds)
        if (status == HttpURLConnection.HTTP_NOT_MODIFIED) return Reply.Unchanged
        if (status == HttpURLConnection.HTTP_NO_CONTENT) return Reply.Success(null, null, answeredAt)
        val stream = if (status < HttpURLConnection.HTTP_BAD_REQUEST) connection.inputStream else connection.errorStream
        val body = stream?.use { readJson(it, startedAt + patience.totalMillis) }
        val error = body?.opt("error") as? String
        return when {
            body == null -> Reply.Unexpected(status, retryAfter)
            status == HttpURLConnection.HTTP_OK || status == HttpURLConnection.HTTP_CREATED ->
                Reply.Success(body, connection.getHeaderField("ETag"), startedAt + (answeredAt - startedAt) / 2)
            error == null -> Reply.Unexpected(status, retryAfter)
            status == HttpURLConnection.HTTP_UNAUTHORIZED && error == "device_revoked" -> Reply.Revoked
            else -> Reply.Refused(status, error, retryAfter)
        }
    }

    private fun readJson(stream: InputStream, deadlineMillis: Long): JSONObject? {
        val content = ByteArrayOutputStream()
        val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = stream.read(chunk)
            if (count == -1) break
            content.write(chunk, 0, count)
            if (content.size() > LARGEST_BODY_BYTES) return null
            if (elapsedMillis() > deadlineMillis) throw IOException("The answer took too long")
        }
        return try {
            JSONObject(content.toByteArray().decodeToString())
        } catch (_: JSONException) {
            null
        } catch (_: StackOverflowError) {
            null
        }
    }

    private companion object {
        const val LONGEST_SILENCE_MILLIS = 60_000
        val brief = Patience(connectMillis = 1_500, readMillis = 3_000, totalMillis = 5_000)
        val patient = Patience(connectMillis = 10_000, readMillis = 15_000, totalMillis = 30_000)
    }
}
