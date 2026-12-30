package io.github.mateof.couto.trebello

import java.time.Duration
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceApiTest {
    private val server = FakeServer()
    private val other = FakeServer()
    private var elapsed = 0L
    private val api = DeviceApi { elapsed }

    @After
    fun close() {
        server.close()
        other.close()
    }

    private fun state(answer: Answer): Reply {
        server.answer(answer)
        return api.state(listOf(server.address), "tbd_app.secret", "\"one\"")
    }

    @Test
    fun `pairing sends exactly the fields of the contract and no token`() {
        server.answer(Answer(201, """{"token":"tbd_app.secret"}"""))

        val reply = api.pair(server.address, "ABCDEFGHJK", PhoneDescription("Brand Model", "Model", "1.2.3"))

        assertEquals("tbd_app.secret", (reply as Reply.Success).body?.getString("token"))
        val request = server.received.single()
        assertEquals("POST /api/devices/v1/pair HTTP/1.1", request.line)
        assertEquals(
            mapOf("code" to "ABCDEFGHJK", "name" to "Brand Model", "model" to "Model", "platform" to "android", "appVersion" to "1.2.3"),
            JSONObject(request.body).toMap(),
        )
        assertFalse("authorization" in request.headers)
    }

    @Test
    fun `the state is asked with the token and the last ETag`() {
        val reply = state(Answer(200, "{}", mapOf("ETag" to "\"two\"")))

        assertEquals("\"two\"", (reply as Reply.Success).etag)
        val request = server.received.single()
        assertEquals("GET /api/devices/v1/state HTTP/1.1", request.line)
        assertEquals("Bearer tbd_app.secret", request.headers["authorization"])
        assertEquals("\"one\"", request.headers["if-none-match"])
        assertEquals(Reply.Unchanged, state(Answer(304)))
    }

    @Test
    fun `only 401 device_revoked revokes`() {
        assertEquals(Reply.Revoked, state(Answer(401, """{"error":"device_revoked"}""")))
        assertEquals(Reply.Refused(401, "unauthorized", null), state(Answer(401, """{"error":"unauthorized"}""")))
        assertEquals(Reply.Refused(403, "device_revoked", null), state(Answer(403, """{"error":"device_revoked"}""")))
        assertEquals(Reply.Unexpected(401, null), state(Answer(401, "<html>device_revoked</html>")))
        assertEquals(Reply.Unexpected(200, null), state(Answer(200, "<html>Accept the terms</html>")))
    }

    @Test
    fun `every other error is told apart and keeps the wait the server asks for`() {
        assertEquals(Reply.Refused(403, "lan_only", null), state(Answer(403, """{"error":"lan_only"}""")))
        assertEquals(Reply.Refused(403, "blocked", null), state(Answer(403, """{"error":"blocked"}""")))
        assertEquals(Reply.Refused(404, "not_found", null), state(Answer(404, """{"error":"not_found"}""")))
        assertEquals(Reply.Refused(409, "devices_unavailable", null), state(Answer(409, """{"error":"devices_unavailable"}""")))
        assertEquals(Reply.Refused(413, "too_large", null), state(Answer(413, """{"error":"too_large"}""")))
        val limited = Answer(429, """{"error":"rate_limited"}""", mapOf("Retry-After" to "17"))
        assertEquals(Reply.Refused(429, "rate_limited", Duration.ofSeconds(17)), state(limited))
        assertEquals(Reply.Unexpected(502, null), state(Answer(502, "<html>Bad gateway</html>")))
        assertEquals(Reply.Unexpected(503, null), state(Answer(503)))
        assertEquals(Reply.Unexpected(200, null), state(Answer(200, """{"collections":""")))
        assertEquals(Reply.Unexpected(200, null), state(Answer(200, "[".repeat(200_000))))
    }

    @Test
    fun `an answer of more than 4 MiB is not read`() {
        fun answerOf(bytes: Int) = Answer(200, """{"a":"${"x".repeat(bytes - 8)}"}""")

        assertTrue(state(answerOf(4 * 1024 * 1024)) is Reply.Success)
        assertEquals(Reply.Unexpected(200, null), state(answerOf(4 * 1024 * 1024 + 1)))
    }

    @Test
    fun `an answer cut in half is not taken for a complete one`() {
        assertFalse(state(Answer(200, "{\"a\":", announcedBytes = 500)) is Reply.Success)
    }

    @Test
    fun `a closed server is a lost connection`() {
        server.close()

        assertEquals(Reply.NoConnection, api.state(listOf(server.address), "tbd_app.secret", null))
    }

    @Test
    fun `a redirect is not followed and the token does not reach the other server`() {
        other.answer(Answer(200, "{}"))

        val reply = state(Answer(302, "", mapOf("Location" to "${other.address.origin}/api/devices/v1/state")))

        assertEquals(Reply.Unexpected(302, null), reply)
        assertTrue(other.received.isEmpty())
    }

    @Test
    fun `the first address is preferred and the second is used when it does not answer as Trebello`() {
        val both = listOf(other.address, server.address)
        other.answer(Answer(200, """{"from":"lan"}"""), Answer(404, "<html>router</html>"), Answer(200, "{}", delayMillis = 6_000))
        server.answer(Answer(200, """{"from":"main"}"""), Answer(200, """{"from":"main"}"""))

        val origins = List(3) { (api.state(both, "tbd_app.secret", null) as Reply.Success).body?.getString("from") }

        assertEquals(listOf("lan", "main", "main"), origins)
    }

    @Test
    fun `the clock is read in the middle of the request`() {
        elapsed = 1_000
        server.beforeAnswering = { elapsed = 3_000 }

        assertEquals(2_000, (state(Answer(200, "{}")) as Reply.Success).elapsedMillis)
    }

    @Test
    fun `leaving tells the server and sends JSON because Android would announce a form that Trebello refuses`() {
        server.answer(Answer(204))

        assertNull((api.unpair(listOf(server.address), "tbd_app.secret") as Reply.Success).body)
        val request = server.received.single()
        assertEquals("DELETE /api/devices/v1/me HTTP/1.1", request.line)
        assertEquals("application/json", request.headers["content-type"])
        assertEquals("{}", request.body)
    }
}
