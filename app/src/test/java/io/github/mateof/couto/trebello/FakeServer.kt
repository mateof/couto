package io.github.mateof.couto.trebello

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

data class Answer(
    val status: Int,
    val body: String = "",
    val headers: Map<String, String> = mapOf("Content-Type" to "application/json"),
    val delayMillis: Long = 0,
    val announcedBytes: Int = body.encodeToByteArray().size,
)

data class Received(val line: String, val headers: Map<String, String>, val body: String) {
    val operations: List<JSONObject>
        get() = JSONObject(body).getJSONArray("ops").let { List(it.length(), it::getJSONObject) }
}

fun answerEach(result: (JSONObject) -> String?): (Received) -> Answer = { batch ->
    val results = batch.operations.map { JSONObject(result(it) ?: """{"ok":true,"id":"r","version":1}""") }
    Answer(200, JSONObject().put("results", JSONArray(results)).toString())
}

class FakeServer : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val answers = ConcurrentLinkedQueue<Answer>()
    val received = ConcurrentLinkedQueue<Received>()
    val batches = ConcurrentLinkedQueue<Received>()
    var beforeAnswering: () -> Unit = {}

    @Volatile
    var answerBatch: (Received) -> Answer = answerEach { null }

    val address = (ServerAddress.parse("http://127.0.0.1:${socket.localPort}") as AddressResult.Valid).address

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (_: java.io.IOException) {
                    break
                }
                thread(isDaemon = true) { connection.use(::answer) }
            }
        }
    }

    fun answer(vararg next: Answer) = answers.addAll(next)

    override fun close() = socket.close()

    private fun answer(connection: Socket) {
        val input = BufferedInputStream(connection.getInputStream())
        val line = input.readLine()
        if (line.isEmpty()) return
        val headers = generateSequence { input.readLine().ifEmpty { null } }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { input.readFully(it) }
        val request = Received(line, headers, body.decodeToString())
        val answer = if ("/batch " in line) {
            batches += request
            answerBatch(request)
        } else {
            received += request
            beforeAnswering()
            answers.poll() ?: Answer(500, "no answer prepared")
        }
        Thread.sleep(answer.delayMillis)
        val head = "HTTP/1.1 ${answer.status} Status\r\nConnection: close\r\nContent-Length: ${answer.announcedBytes}\r\n" +
            answer.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
        connection.getOutputStream().apply {
            write((head + answer.body).encodeToByteArray())
            flush()
        }
    }

    private fun InputStream.readLine(): String =
        generateSequence { read().takeIf { it != -1 && it != '\n'.code } }.map { it.toChar() }.joinToString("").trimEnd('\r')

    private fun InputStream.readFully(target: ByteArray) {
        var position = 0
        while (position < target.size) position += read(target, position, target.size - position)
    }
}
