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
    var unprepared = Answer(500, "no answer prepared")
    var answerState: ((Received) -> Answer)? = null
    var beforeAnswering: () -> Unit = {}

    val followers = ConcurrentLinkedQueue<Received>()
    private val open = ConcurrentLinkedQueue<Socket>()
    val following: Int
        get() = open.size
    private val eventAnswers = ConcurrentLinkedQueue<Answer>()

    @Volatile
    var isStreaming = false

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

    fun answerEvents(vararg next: Answer) = eventAnswers.addAll(next)

    fun emit(event: String) = open.forEach { it.write("event: $event\ndata: {}\n\n") }

    fun hangUp() = generateSequence(open::poll).forEach(Socket::close)

    override fun close() {
        hangUp()
        socket.close()
    }

    private fun follow(connection: Socket) {
        connection.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nConnection: close\r\n\r\n")
        connection.write("event: ready\ndata: {}\n\n: ping\n\n")
        open += connection
        try {
            while (connection.getInputStream().read() != -1) Unit
        } catch (_: java.io.IOException) {
            return
        } finally {
            open -= connection
        }
    }

    private fun Socket.write(text: String) = getOutputStream().run {
        write(text.encodeToByteArray())
        flush()
    }

    private fun answer(connection: Socket) {
        val input = BufferedInputStream(connection.getInputStream())
        val line = input.readLine()
        if (line.isEmpty()) return
        val headers = generateSequence { input.readLine().ifEmpty { null } }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { input.readFully(it) }
        val request = Received(line, headers, body.decodeToString())
        if ("/events " in line) {
            followers += request
            if (isStreaming && eventAnswers.isEmpty()) return follow(connection)
        }
        val answer = if ("/events " in line) {
            eventAnswers.poll() ?: Answer(503, """{"error":"stopping"}""")
        } else if ("/batch " in line) {
            batches += request
            answerBatch(request)
        } else {
            val prepared = answers.poll()
            received += request
            beforeAnswering()
            prepared ?: answerState?.takeIf { "/state " in line }?.invoke(request) ?: unprepared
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
