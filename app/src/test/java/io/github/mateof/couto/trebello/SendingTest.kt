package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.RequestStatus
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.Tracking
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val TOKEN = "tbd_app.0123456789secret"

class SendingTest {
    private val server = FakeServer()
    private val storage = TestStorage()
    private val box = TestBox()
    private val phone = TestPhone()
    private var elapsed = 0L
    private lateinit var store: StateStore
    private lateinit var links: LinkStore
    private lateinit var outbox: Outbox
    private lateinit var trebello: Trebello

    @Before
    fun start() {
        phone.report = phoneReport()
        phone.apps = listOf(InstalledApp("video", "Video", isSystem = false, isEssential = false, isUnreviewed = false, installedAtMillis = 1))
        open()
        store.update { LocalState(isSetUp = true) }
    }

    @After
    fun close() = server.close()

    private fun open() {
        val opened = storage.open()
        store = StateStore(opened) { false }
        links = LinkStore(opened, box)
        outbox = Outbox(opened) { elapsed }
        trebello = trebelloIn(opened, store, links, outbox, phone) { elapsed }
    }

    private fun paired(device: String = "d1") = Answer(
        201,
        """{"token":"$TOKEN","device":{"id":"$device"},"app":{"name":"Couto"},"lanUrl":null,"serverTime":$SERVER_TIME}""",
    )

    private fun state(vararg requests: String) = Answer(
        200,
        """{"serverTime":$SERVER_TIME,"truncated":[],"collections":{"dispositivos":[{"id":"d1","version":1,"data":{}}],"reglas":[],"solicitudes":[${requests.joinToString()}]}}""",
    )

    private fun pair(device: String = "d1") = runBlocking {
        server.answer(paired(device), state())
        assertEquals(PairResult.LINKED, trebello.pair(server.address, "ABCDEFGHJK"))
    }

    private fun sync(answer: Answer = Answer(304), minutes: Int = 1) = runBlocking {
        server.answer(answer)
        elapsed += minutes * 60_000
        trebello.syncIfDue()
    }

    private val operations: List<JSONObject>
        get() = server.batches.flatMap { it.operations }

    private fun sent(collection: String) = operations.filter { it.getString("collection") == collection }

    private fun notice(id: String, type: NoticeType = NoticeType.PIN_FAILURES) = trebello.noticed(Notice(id, type, Instant.ofEpochMilli(SERVER_TIME)))

    private fun refusing(collection: String, status: Int, error: String, details: String = "{}") = answerEach {
        """{"ok":false,"status":$status,"error":"$error","details":$details}""".takeIf { _ -> it.getString("collection") == collection }
    }

    private fun savedText() = listOf(storage.main, storage.backup).flatMap { it.walk().filter(File::isFile) }.joinToString { it.readText() }

    @Test
    fun `linking sends the key once then the status the usage and the inventory`() {
        assertNull(links.unlockKey())
        pair()

        assertEquals(listOf(KEYS, STATUS, USAGE, INVENTORY), operations.map { it.getString("collection") })
        assertEquals(LATEST, sent(KEYS).single().getString("key"))
        assertEquals(trebello.unlockKey()?.toHex(), sent(KEYS).single().getJSONObject("data").getString("clave"))
        assertTrue(checkNotNull(links.link.value).hasUnlockCodes)
        sync(minutes = 10)
        assertEquals(1, sent(KEYS).size)
        assertTrue(server.batches.first().headers.getValue("authorization").endsWith(TOKEN))
    }

    @Test
    fun `the key is never written as it is and there are no codes until the server has it`() {
        server.answerBatch = { Answer(503, """{"error":"stopping"}""") }
        pair()
        val hex = checkNotNull(trebello.unlockKey()).toHex()

        assertFalse(checkNotNull(links.link.value).hasUnlockCodes)
        assertFalse(hex in savedText())
        assertFalse(hex in links.link.value.toString() + outbox.waiting)
        open()
        server.answerBatch = answerEach { null }
        sync(minutes = 60)

        assertEquals(hex, sent(KEYS).last().getJSONObject("data").getString("clave"))
        assertTrue(checkNotNull(links.link.value).hasUnlockCodes)
    }

    @Test
    fun `a phone linked before the codes existed creates its key and sends it when it starts`() {
        pair()
        val file = File(storage.main, "link.json")
        val old = JSONObject(file.readText()).put("version", 1).put("token", box.seal("trebello", TOKEN)).apply { listOf("keyAlias", "unlockKey", "isUnlockKeySent").forEach(::remove) }
        listOf(storage.main, storage.backup).forEach { File(it, "link.json").writeText(old.toString()) }
        open()
        assertNull(trebello.unlockKey())
        server.batches.clear()

        sync(minutes = 10)

        assertEquals(checkNotNull(trebello.unlockKey()).toHex(), sent(KEYS).single().getJSONObject("data").getString("clave"))
        assertTrue(checkNotNull(links.link.value).hasUnlockCodes)
    }

    @Test
    fun `linking again makes another key`() {
        pair()
        val first = trebello.unlockKey()?.toHex()
        pair()

        assertNotEquals(first, trebello.unlockKey()?.toHex())
        assertEquals(2, sent(KEYS).size)
    }

    @Test
    fun `without changes the status is sent every five minutes and the inventory never again`() {
        pair()
        repeat(12) { sync() }

        assertEquals(3, sent(STATUS).size)
        assertEquals(1, sent(INVENTORY).size)
        phone.isInteractive = false
        sync(minutes = 5)
        repeat(5) { sync(minutes = 5) }
        assertEquals(5, sent(STATUS).size)
    }

    @Test
    fun `what matters is sent at once`() {
        pair()
        phone.report = phoneReport(battery = 10)
        trebello.phoneChanged()
        sync()
        assertEquals(1, sent(STATUS).size)

        phone.report = phoneReport(LocalState(lock = LockOrder("one")))
        trebello.phoneChanged()
        sync(minutes = 0)

        assertEquals("orden", sent(STATUS).last().getJSONObject("data").getJSONObject("pantalla").getString("modo"))
    }

    @Test
    fun `notices made without network arrive in order and once`() {
        pair()
        server.answerBatch = { Answer(500) }
        repeat(23) { notice("n$it") }
        sync()
        open()
        server.answerBatch = answerEach { null }
        server.batches.clear()

        repeat(4) { sync(minutes = 15) }

        assertEquals(List(23) { "n$it" }, sent(NOTICES).map { it.getString("key") })
        assertTrue(server.batches.all { batch -> batch.operations.count { it.getString("collection") == NOTICES } <= 10 })
        assertEquals(emptyList<Outgoing>(), outbox.waiting)
    }

    @Test
    fun `an answer that is lost repeats the same key and never makes another notice`() {
        pair()
        server.answerBatch = { Answer(200, "{", announcedBytes = 900) }
        notice("n1")
        sync()
        server.answerBatch = answerEach { null }
        sync(minutes = 15)

        assertEquals(setOf("n1"), sent(NOTICES).map { it.getString("key") }.toSet())
        assertEquals(1, sent(NOTICES).map { it.toString() }.distinct().size)
        assertEquals(emptyList<Outgoing>(), outbox.waiting)
    }

    @Test
    fun `a limit of one collection waits what the server says without stopping the others`() {
        pair()
        server.answerBatch = refusing(NOTICES, 429, "rate_limited", """{"retryAfterSeconds":150}""")
        notice("n1")
        sync()
        server.batches.clear()
        server.answerBatch = answerEach { null }

        trebello.askForTime(null, 15)
        sync()
        assertEquals(listOf(REQUESTS), operations.map { it.getString("collection") })
        assertNull(trebello.status.value.problem)
        sync()
        assertEquals(0, sent(NOTICES).size)
        sync()
        assertEquals(1, sent(NOTICES).size)
    }

    @Test
    fun `what the server does not accept is set aside and told and the rest is sent`() {
        listOf(400, 403).forEach { status ->
            pair()
            server.answerBatch = refusing(NOTICES, status, "invalid$status")
            notice("n$status")
            sync(minutes = 5)
            server.batches.clear()
            sync(minutes = 5)

            assertEquals(0, sent(NOTICES).size)
            assertEquals("invalid$status", trebello.refusals.value.last().error)
        }
    }

    @Test
    fun `when a whole batch is refused only the guilty one is set aside`() {
        pair()
        listOf(400, 413).forEach { status ->
            server.answerBatch = { batch ->
                if (batch.operations.any { it.getString("key") == "bad$status" }) Answer(status, """{"error":"too_large"}""") else answerEach { null }(batch)
            }
            listOf("a$status", "bad$status", "b$status").forEach { notice(it) }
            sync(minutes = 2)

            assertEquals(emptyList<Outgoing>(), outbox.waiting)
            assertEquals("bad$status", trebello.refusals.value.last().key)
        }
        assertEquals(2, trebello.refusals.value.size)
    }

    @Test
    fun `a conflict waits and is tried again`() {
        pair()
        server.answerBatch = refusing(NOTICES, 409, "too_many_records")
        notice("n1")
        sync()
        assertEquals(1, outbox.waiting.size)
        server.answerBatch = answerEach { null }
        sync()

        assertEquals(emptyList<Outgoing>(), outbox.waiting)
        assertEquals(emptyList<Refusal>(), trebello.refusals.value)
    }

    @Test
    fun `strange answers to a batch lose nothing`() {
        pair()
        notice("n1")
        listOf("[]", "{}", """{"results":[]}""", """{"results":[3,null,"x"]}""", """{"results":[null]}""", """{"results":[{"ok":"yes"}]}""", "<html>").forEach { body ->
            server.answerBatch = { Answer(200, body) }
            sync(minutes = 30)
            assertTrue(body, outbox.waiting.any { it.key == "n1" })
        }
    }

    @Test
    fun `a phone revoked while sending forgets its token and its key and keeps what waited`() {
        val revoked = listOf<(Received) -> Answer>(
            { Answer(401, """{"error":"device_revoked"}""") },
            refusing(NOTICES, 401, "device_revoked"),
        )
        revoked.forEach { answer ->
            pair()
            server.answerBatch = answer
            notice("n1")
            sync()

            assertTrue(checkNotNull(links.link.value).isRevoked)
            assertNull(trebello.unlockKey())
            assertNull(links.link.value?.sealedUnlockKey)
            assertTrue(box.isDestroyed)
            assertTrue(outbox.waiting.any { it.key == "n1" })
            server.answerBatch = answerEach { null }
        }
        server.batches.clear()

        pair()

        assertEquals(1, sent(NOTICES).size)
    }

    @Test
    fun `an answer that arrives after forgetting the link does not write the queue again`() {
        listOf(answerEach { null }, refusing(NOTICES, 403, "forbidden")).forEach { answer ->
            pair()
            notice("n1")
            server.answerBatch = { batch ->
                trebello.forget()
                answer(batch)
            }
            sync()

            assertEquals(emptyList<String>(), storage.main.list()!!.filter { "outbox" in it || "link" in it })
            assertNull(trebello.link.value)
            server.answerBatch = answerEach { null }
        }
    }

    @Test
    fun `what was accepted before being revoked is not sent again`() {
        pair()
        server.answerBatch = refusing(NOTICES, 401, "device_revoked")
        trebello.askForTime(null, 15)
        notice("n1")
        sync()

        assertEquals(listOf("n1"), outbox.waiting.map { it.key })
    }

    @Test
    fun `linking to another place does not send what waited for the first`() {
        pair()
        server.answerBatch = { Answer(500) }
        notice("n1")
        trebello.askForTime("video", 15)
        sync()
        server.answerBatch = answerEach { null }
        server.batches.clear()

        pair(device = "d2")

        assertEquals(0, sent(NOTICES).size + sent(REQUESTS).size)
        assertEquals(0, store.state.value.requests.size)
        assertEquals(1, sent(INVENTORY).size)
    }

    @Test
    fun `forgetting the link destroys the queue the key and what was told`() {
        pair()
        server.answerBatch = { Answer(500) }
        trebello.askForTime("video", 15)
        notice("n1")
        trebello.forget()

        assertEquals(emptyList<Outgoing>(), outbox.waiting)
        assertTrue(box.isDestroyed)
        assertNull(trebello.unlockKey())
        assertEquals(LocalState(isSetUp = true), store.state.value)
        assertFalse(listOf("n1", "The video", "unlockKey").any { it in savedText() })
        notice("n2")
        trebello.askForTime(null, 15)
        assertEquals(emptyList<Outgoing>(), outbox.waiting)
        assertEquals(0, store.state.value.requests.size)
    }

    @Test
    fun `asking for time shows it waiting sends it and shows the answer`() {
        pair()
        server.close()
        trebello.askForTime("video", 30)
        val asked = store.state.value.requests.single()
        assertEquals(RequestStatus.PENDING, asked.status)

        val data = JSONObject(outbox.waiting.single { it.collection == REQUESTS }.data)

        assertSameJson("""{"paquete":"video","nombre":"The video","minutos":30,"pedidaEn":${asked.askedAt.toEpochMilli()}}""", data)
        runBlocking { trebello.syncIfDue() }
        assertEquals(listOf(asked), store.state.value.requests)
    }

    @Test
    fun `a request already sent and approved is shown as approved`() {
        pair()
        trebello.askForTime(null, 30)
        runBlocking {
            server.answer(Answer(304))
            trebello.syncIfDue()
        }
        assertEquals(1, sent(REQUESTS).size)
        val askedAt = store.state.value.requests.single().askedAt.toEpochMilli()

        sync(state("""{"id":"s1","version":2,"data":{"origen":"movil","estado":"aprobada","minutos":30,"concedidos":15,"pedidaEn":$askedAt,"contestadaEn":$SERVER_TIME}}"""))

        assertEquals(RequestStatus.APPROVED to 15, store.state.value.requests.single().let { it.status to it.grantedMinutes })
        assertEquals(1, store.state.value.grants.size)
    }

    @Test
    fun `a request that the server refuses is shown as refused`() {
        pair()
        server.answerBatch = refusing(REQUESTS, 403, "forbidden")
        trebello.askForTime(null, 30)
        sync()

        assertEquals(RequestStatus.NOT_ACCEPTED, store.state.value.requests.single().status)
        assertNotNull(trebello.refusals.value.singleOrNull())
    }

    @Test
    fun `notices the panel does not know are not sent`() {
        pair()
        notice("n1", NoticeType.STORAGE_FULL)

        assertEquals(emptyList<Outgoing>(), outbox.waiting)
    }

    private val route = Tracking("7fa1", Duration.ofMinutes(1))

    private fun move(minutes: Int, tracking: Tracking = route) {
        store.update { it.copy(tracking = route) }
        trebello.moved(Position(Instant.ofEpochMilli(SERVER_TIME + minutes * 60_000L), 42.0, -8.0, 9), tracking)
    }

    private fun trackFiles() = storage.main.list().orEmpty().filter { it.startsWith("track-") }

    private fun tracked(tracking: String) = Answer(
        200,
        """{"serverTime":$SERVER_TIME,"truncated":[],"collections":{"dispositivos":[{"id":"d1","version":1,"data":{"seguimiento":$tracking}}],"reglas":[],"solicitudes":[]}}""",
    )

    @Test
    fun `a route sends its hour whole at most once a minute`() {
        pair()
        server.batches.clear()

        move(0)
        sync(minutes = 1)
        move(1)
        sync(minutes = 0)
        assertEquals(1, sent(TRACK).size)
        sync(minutes = 1)

        assertEquals(2, sent(TRACK).size)
        assertEquals(2, sent(TRACK).last().getJSONObject("data").getJSONArray("puntos").length())
        assertEquals(1, sent(TRACK).map { it.getString("key") }.toSet().size)
        val batches = server.batches.size
        sync(minutes = 1)
        assertEquals(batches, server.batches.size)
    }

    @Test
    fun `with the screen off the last position of a route does not wait for the next routine`() {
        pair()
        phone.isInteractive = false
        move(0)
        sync(minutes = 5)
        move(1)
        sync(minutes = 0)

        sync(minutes = 1)

        assertEquals(2, sent(TRACK).last().getJSONObject("data").getJSONArray("puntos").length())
    }

    @Test
    fun `a week of positions without network waits behind everything else and leaves nothing out`() {
        pair()
        server.batches.clear()
        repeat(7 * 24) { move(it * 60) }
        repeat(12) { notice("n$it") }
        trebello.askForTime(null, 15)

        sync()

        val first = server.batches.first().operations.map { it.getString("collection") }
        assertEquals(listOf(REQUESTS) + List(10) { NOTICES }, first.filter { it != TRACK && it != STATUS && it != USAGE })
        assertEquals(first.size - first.count { it == TRACK }, first.indexOf(TRACK))
        assertTrue(outbox.waiting.none { it.collection == TRACK })
        repeat(30) { sync() }
        assertEquals(12, sent(NOTICES).size)
        assertEquals(7 * 24, sent(TRACK).map { it.getString("key") }.toSet().size)
        assertEquals(sent(TRACK).size, sent(TRACK).map { it.getString("key") }.toSet().size)
    }

    @Test
    fun `positions that the server refuses are told and do not stop the rest nor are repeated`() {
        pair()
        server.answerBatch = refusing(TRACK, 403, "forbidden")
        move(0)
        notice("one")

        repeat(3) { sync() }

        assertEquals(1, sent(TRACK).size)
        assertEquals(1, sent(NOTICES).size)
        assertEquals(listOf(TRACK), trebello.refusals.value.map { it.collection })
    }

    @Test
    fun `the phone follows its route only while the panel asks for it and it is linked`() {
        assertNull(trebello.trackingInEffect())
        pair()
        assertNull(trebello.trackingInEffect())

        sync(tracked("""{"activo":true,"id":"7fa1","desde":1}"""), minutes = 10)
        open()
        assertEquals(Tracking("7fa1", Duration.ofMinutes(1)), trebello.trackingInEffect())
        sync(tracked("""{"activo":false,"id":"7fa1"}"""), minutes = 10)
        assertNull(trebello.trackingInEffect())
        sync(tracked("""{"activo":true,"id":"8","cada":30}"""), minutes = 10)
        assertEquals(Tracking("8", Duration.ofSeconds(30)), trebello.trackingInEffect())
        sync(tracked("null"), minutes = 10)
        assertNull(trebello.trackingInEffect())
    }

    private fun lost(tracking: String = "null") = Answer(
        200,
        """{"serverTime":$SERVER_TIME,"truncated":[],"collections":{"dispositivos":[{"id":"d1","version":1,"data":{"seguimiento":$tracking,"perdido":{"activo":true,"id":"3c9","mensaje":"Call us","telefono":"600 000 000"}}}],"reglas":[],"solicitudes":[]}}""",
    )

    @Test
    fun `a lost phone is followed as often as usual or more and goes back to what it did when it is found`() {
        pair()
        sync(lost(), minutes = 10)
        open()
        assertEquals("3c9", store.state.value.lostMode?.id)
        assertEquals(Tracking("3c9", Duration.ofMinutes(1)), trebello.trackingInEffect())
        trebello.moved(Position(Instant.ofEpochMilli(SERVER_TIME), 40.0, -4.5, 9), Tracking("3c9", Duration.ofMinutes(1)))
        assertEquals(1, trackFiles().size)

        sync(lost("""{"activo":true,"id":"8","cada":3600}"""), minutes = 10)
        assertEquals(Tracking("8", Duration.ofMinutes(1)), trebello.trackingInEffect())
        sync(lost("""{"activo":true,"id":"8","cada":30}"""), minutes = 10)
        assertEquals(Tracking("8", Duration.ofSeconds(30)), trebello.trackingInEffect())
        sync(tracked("""{"activo":true,"id":"8","cada":3600}"""), minutes = 10)
        assertEquals(Tracking("8", Duration.ofHours(1)), trebello.trackingInEffect())
        sync(tracked("null"), minutes = 10)
        assertNull(trebello.trackingInEffect())
    }

    @Test
    fun `unlinking or being revoked ends the lost mode and deletes its message and the phone but not the lock`() {
        val ends = listOf<() -> Unit>(
            { trebello.forget() },
            { sync(Answer(401, """{"error":"device_revoked"}"""), minutes = 10) },
            {
                server.answerBatch = { Answer(401, """{"error":"device_revoked"}""") }
                sync(minutes = 10)
            },
        )
        ends.forEachIndexed { way, end ->
            server.answerBatch = answerEach { null }
            pair()
            sync(lost(), minutes = 10)
            store.update { it.copy(lock = LockOrder("order"), openedLostModes = setOf("older")) }
            assertTrue("way $way", "Call us" in savedText() && "600 000 000" in savedText())
            assertTrue("way $way", server.batches.none { "Call us" in it.body || "600 000 000" in it.body })
            val before = phone.changes

            end()

            assertNull("way $way", store.state.value.lostMode)
            assertFalse("way $way", "Call us" in savedText() || "600 000 000" in savedText())
            assertEquals("way $way", LockOrder("order") to setOf("older"), store.state.value.let { it.lock to it.openedLostModes })
            assertTrue("way $way", phone.changes > before)
            assertNull("way $way", trebello.trackingInEffect())
        }
    }

    @Test
    fun `a lost mode that was still saved after being revoked is forgotten at the next check`() {
        pair()
        links.revoke(checkNotNull(links.link.value))
        store.update { it.copy(lostMode = LostMode("3c9", "Call us")) }

        trebello.trackingInEffect()

        assertNull(store.state.value.lostMode)
    }

    @Test
    fun `unlinking or being revoked stops the route and deletes the positions`() {
        listOf({ trebello.forget() }, { sync(Answer(401, """{"error":"device_revoked"}"""), minutes = 10) }).forEach { end ->
            pair()
            sync(tracked("""{"activo":true,"id":"7fa1"}"""), minutes = 10)
            server.answerBatch = { Answer(500, "oops") }
            move(0)
            assertTrue(storage.main.list().orEmpty().any { it.startsWith("track-") })

            end()

            assertNull(trebello.trackingInEffect())
            assertTrue(storage.main.list().orEmpty().none { it.startsWith("track-") })
            server.answerBatch = answerEach { null }
        }
    }

    @Test
    fun `unlinking deletes the positions and the route at once`() {
        pair()
        sync(tracked("""{"activo":true,"id":"7fa1"}"""), minutes = 10)
        move(0)

        trebello.forget()

        assertTrue(storage.main.list().orEmpty().none { it.startsWith("track-") })
        assertNull(store.state.value.tracking)
    }

    @Test
    fun `the position of a route that is no longer the current one is thrown away`() {
        pair()

        move(0, tracking = Tracking("older", Duration.ofMinutes(1)))
        assertEquals(emptyList<String>(), trackFiles())
        move(0)
        assertEquals(1, trackFiles().size)
    }

    @Test
    fun `a position that arrives after unlinking or being revoked is thrown away`() {
        pair()
        links.revoke(checkNotNull(links.link.value))
        move(0)
        assertEquals(emptyList<String>(), trackFiles())

        trebello.forget()
        move(1)
        assertEquals(emptyList<String>(), trackFiles())
    }

    @Test
    fun `unlinking and being revoked while sending or reading stop the route without waiting for the next check`() {
        val revoked = """{"error":"device_revoked"}"""
        val ways = listOf<() -> Unit>(
            { trebello.forget() },
            { sync(Answer(401, revoked), minutes = 10) },
            {
                server.answerBatch = { Answer(401, revoked) }
                sync(minutes = 10)
            },
            {
                server.answerBatch = refusing(TRACK, 401, "device_revoked")
                sync(minutes = 10)
            },
        )
        ways.forEachIndexed { way, end ->
            server.answerBatch = answerEach { null }
            pair()
            server.answerBatch = { Answer(500, "oops") }
            move(0)
            val before = phone.changes

            end()

            assertTrue("way $way", links.link.value?.isRevoked != false)
            assertTrue("way $way", phone.changes > before)
            assertEquals("way $way", emptyList<String>(), trackFiles())
        }
    }

    @Test
    fun `without connection the positions do not bring the next attempt forward`() {
        pair()
        server.batches.clear()
        server.unprepared = Answer(503, "down")
        server.answerBatch = { Answer(503, "down") }
        val requests = server.received.size

        repeat(60) {
            move(it)
            elapsed += 60_000
            runBlocking { trebello.syncIfDue() }
        }

        val attempts = server.received.size - requests
        assertTrue("$attempts attempts", attempts in 3..10)
    }

    @Test
    fun `only an order can be missing for good and the rest is sent again`() {
        pair()
        server.answerBatch = refusing(NOTICES, 404, "not_found")
        notice("one")
        sync()
        assertEquals(listOf(NOTICES), outbox.waiting.map { it.collection })
        assertEquals(emptyList<Refusal>(), trebello.refusals.value)
    }

    @Test
    fun `positions older than seven days are forgotten also while the route goes on`() {
        pair()
        move(0)
        phone.time = Instant.ofEpochMilli(SERVER_TIME) + Duration.ofDays(8)

        assertEquals(route, trebello.trackingInEffect())

        assertEquals(emptyList<String>(), trackFiles())
    }

    @Test
    fun `the usage of the day that ended is sent besides the one of today`() {
        pair()
        trebello.dayEnded(usedToday.copy(day = usedToday.day.minusDays(1)))
        sync(minutes = 5)

        assertEquals(setOf("2026-03-09", "2026-03-10"), sent(USAGE).map { it.getString("key") }.toSet())
    }
}
