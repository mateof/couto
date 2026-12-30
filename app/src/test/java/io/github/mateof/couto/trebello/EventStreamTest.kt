package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EventStreamTest {
    private val server = FakeServer()
    private val box = TestBox()
    private val phone = TestPhone()
    private val scope = CoroutineScope(Dispatchers.Default)
    private lateinit var trebello: Trebello

    @Volatile
    private var elapsed = 0L

    @Before
    fun start() {
        val storage = TestStorage().open()
        val store = StateStore(storage) { false }.apply { update { LocalState(isSetUp = true) } }
        trebello = trebelloIn(storage, store, LinkStore(storage, box), Outbox(storage) { elapsed }, phone) { elapsed }
        server.answer(Answer(201, """{"token":"tbd_app.secret","device":{"id":"d1"},"app":{"name":"Couto"},"lanUrl":null,"serverTime":$SERVER_TIME}"""))
        server.unprepared = Answer(304)
        runBlocking { trebello.pair(server.address, "ABCDEFGHJK") }
        server.isStreaming = true
    }

    @After
    fun close() {
        scope.cancel()
        server.close()
    }

    private fun run() {
        scope.launch { trebello.run() }
    }

    private val reads: Int
        get() = server.received.count { "/state " in it.line }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(500) { if (condition()) return else Thread.sleep(10) }
        throw AssertionError("It did not happen in time: $reads ${server.followers.size} ${phone.waits}")
    }

    private fun follow(): Int {
        val before = reads
        run()
        waitUntil { reads == before + 1 && phone.waits.last() == 300_000L }
        return reads
    }

    @Test
    fun `it follows the server with the token and reads the state once connected`() {
        follow()

        val request = server.followers.single()
        assertEquals("GET /api/devices/v1/events HTTP/1.1", request.line)
        assertEquals("Bearer tbd_app.secret", request.headers["authorization"])
        assertEquals("text/event-stream", request.headers["accept"])
        assertEquals("identity", request.headers["accept-encoding"])
    }

    @Test
    fun `a change is read at once and what is not a change is ignored`() {
        val before = follow()

        server.emit("other")
        server.emit("sync")

        waitUntil { reads == before + 1 }
        Thread.sleep(200)
        assertEquals(before + 1, reads)
    }

    @Test
    fun `sending something of its own does not read the state again`() {
        val before = follow()

        trebello.askForTime(null, 15)

        waitUntil { server.batches.any { "solicitudes" in it.body } }
        assertEquals(before, reads)
    }

    @Test
    fun `a change and a reading at the same time are never two readings at once`() {
        val before = follow()
        var atOnce = 0
        var most = 0
        server.beforeAnswering = {
            synchronized(this) { most = maxOf(most, ++atOnce) }
            Thread.sleep(100)
            synchronized(this) { atOnce-- }
        }

        repeat(5) {
            server.emit("sync")
            trebello.syncSoon()
        }

        waitUntil { reads > before }
        Thread.sleep(500)
        assertEquals(1, most)
        assertTrue("${reads - before}", reads - before <= 2)
    }

    @Test
    fun `while it follows the server it asks less and when it stops it asks as before`() {
        follow()
        phone.isInteractive = false
        trebello.syncSoon()
        waitUntil { phone.waits.last() == 900_000L }

        server.isStreaming = false
        server.hangUp()

        waitUntil { phone.waits.last() == 300_000L }
        phone.isInteractive = true
        trebello.syncSoon()
        waitUntil { phone.waits.last() == 60_000L }
    }

    @Test
    fun `it comes back after a cut waiting longer each time and at once when the network returns`() {
        follow()
        server.isStreaming = false
        server.hangUp()
        waitUntil { phone.waits.last() == 60_000L }
        Thread.sleep(100)
        assertEquals(1, server.followers.size)

        elapsed += 999
        retry()
        assertEquals(1, server.followers.size)
        elapsed += 1
        retry()
        waitUntil { server.followers.size == 2 }
        Thread.sleep(100)
        elapsed += 1_999
        retry()
        assertEquals(2, server.followers.size)

        server.isStreaming = true
        trebello.networkChanged()

        waitUntil { server.followers.size == 3 && phone.waits.last() == 300_000L }
    }

    private fun retry() {
        trebello.syncSoon()
        Thread.sleep(200)
    }

    @Test
    fun `the wait that the server asks for is kept even when the network changes`() {
        server.answerEvents(Answer(429, """{"error":"rate_limited"}""", mapOf("Retry-After" to "120")))
        run()
        waitUntil { server.followers.size == 1 }
        Thread.sleep(100)

        trebello.networkChanged()
        Thread.sleep(200)
        assertEquals(1, server.followers.size)

        elapsed += 120_000
        retry()
        waitUntil { server.followers.size == 2 }
    }

    @Test
    fun `a new network closes the old connection opens only another and reads once`() {
        val before = follow()

        trebello.networkChanged()

        waitUntil { server.followers.size == 2 && server.following == 1 && reads == before + 1 }
        trebello.networkValidated()
        Thread.sleep(200)
        assertEquals(before + 1, reads)
        server.isStreaming = false
        server.hangUp()
        waitUntil { phone.waits.last() == 60_000L }
        trebello.networkValidated()
        waitUntil { reads == before + 2 }
    }

    @Test
    fun `a connection silent for too long is opened again`() {
        follow()

        elapsed += 75_001
        trebello.syncSoon()

        waitUntil { server.followers.size == 2 && server.following == 1 }
    }

    @Test
    fun `being revoked while connected forgets the token and nothing else is asked`() {
        val before = follow()

        server.emit("revoked")

        waitUntil { trebello.link.value?.isRevoked == true && box.isDestroyed && phone.waits.last() == null }
        assertEquals(before, reads)
        trebello.networkChanged()
        Thread.sleep(200)
        assertEquals(1, server.followers.size)
    }

    @Test
    fun `being revoked when connecting forgets the token and no other refusal does`() {
        server.answerEvents(
            Answer(401, """{"error":"unauthorized"}"""),
            Answer(403, """{"error":"lan_only"}"""),
            Answer(200, "<html>portal</html>", mapOf("Content-Type" to "text/html")),
        )
        run()
        repeat(3) { count ->
            waitUntil { server.followers.size == count + 1 }
            Thread.sleep(100)
            assertFalse(checkNotNull(trebello.link.value).isRevoked)
            if (count == 2) server.answerEvents(Answer(401, """{"error":"device_revoked"}"""))
            trebello.networkChanged()
        }

        waitUntil { trebello.link.value?.isRevoked == true }
        assertEquals(4, server.followers.size)
    }

    @Test
    fun `unlinking closes the connection`() {
        follow()

        trebello.forget()

        waitUntil { server.following == 0 }
        assertEquals(1, server.followers.size)
    }

    @Test
    fun `events are read by lines and a line without end is refused`() {
        val read = mutableListOf<ServerEvent>()
        var heard = 0

        ": ping\n\nevent: sync\r\ndata: {}\r\n\r\ndata: {}\n\nevent: nothing\n\nevent:revoked\n\nevent: sync\n\n".byteInputStream().readEvents({ heard++ }, read::add)

        assertEquals(listOf(ServerEvent.SYNC, ServerEvent.REVOKED), read)
        assertEquals(11, heard)
        assertThrows(IOException::class.java) { "x".repeat(2_000).byteInputStream().readEvents({}, {}) }
    }
}
