package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TOKEN = "tbd_app.0123456789secret"
const val SERVER_TIME = 1_772_643_600_000L

class TrebelloTest {
    private val server = FakeServer()
    private val storage = TestStorage()
    private val box = TestBox()
    private val phone = TestPhone()
    private var elapsed = 0L
    private val local = LocalState(isSetUp = true, rules = RuleSet(apps = mapOf("old" to AppAccess.BLOCKED)), lock = LockOrder("local"))
    private var store = StateStore(storage.open()) { false }.apply { update { local } }
    private var trebello = open()

    private fun open(): Trebello = storage.open().let {
        store = StateStore(it) { false }
        val outbox = Outbox(it) { elapsed }
        Trebello(LinkStore(it, box), store, DeviceApi { elapsed }, SyncPlan({ elapsed }, { 1.0 }), phone, outbox, Reports(outbox, phone) { elapsed })
    }

    @After
    fun close() = server.close()

    private val paired = Answer(
        201,
        """{"token":"$TOKEN","device":{"id":"d1"},"app":{"name":"Couto"},"lanUrl":"http://192.168.1.10:3000","serverTime":$SERVER_TIME}""",
    )

    private fun state(app: String, etag: String = "\"one\"", more: String = "") = Answer(
        200,
        """{"serverTime":$SERVER_TIME,"device":{"id":"d1","name":"Phone"},"lanUrl":null,"truncated":[]$more,"collections":{
        "dispositivos":[{"id":"d1","version":1,"updatedAt":1,"data":{}}],"solicitudes":[],
        "reglas":[{"id":"r","version":1,"updatedAt":1,"data":{"tipo":"app","paquete":"$app","acceso":"bloqueada"}}]}}""",
        mapOf("ETag" to etag),
    )

    private fun pair(first: Answer = state("game")): PairResult = runBlocking {
        server.answer(paired, first)
        trebello.pair(server.address, "ABCDEFGHJK")
    }

    private fun sync(answer: Answer) = runBlocking {
        server.answer(answer)
        elapsed += 24 * 60 * 60 * 1000
        trebello.syncIfDue()
    }

    private val apps: Set<String>
        get() = store.state.value.rules.apps.keys

    @Test
    fun `linking replaces the rules at once keeps the local lock and learns the time`() {
        assertEquals(PairResult.LINKED, pair())

        assertEquals(setOf("game"), apps)
        assertEquals(LockOrder("local"), store.state.value.lock)
        assertEquals(ClockAnchor(SERVER_TIME, 0), phone.anchor)
        assertEquals(1, phone.changes)
        assertEquals("Couto", trebello.link.value?.appName)
        assertNull(trebello.link.value?.lan)
    }

    @Test
    fun `the token is never written as it is nor shown when printed`() {
        pair()

        val written = listOf(storage.main, storage.backup).flatMap { it.walk().filter(File::isFile) }.joinToString { it.readText() }
        assertFalse(TOKEN in written)
        assertFalse(TOKEN in trebello.link.value.toString() + trebello.status.value)
    }

    @Test
    fun `an unchanged state is asked with its ETag and keeps the rules`() {
        pair()

        sync(Answer(304))

        assertEquals("\"one\"", server.received.last().headers["if-none-match"])
        assertEquals(setOf("game"), apps)
        assertNull(trebello.status.value.problem)
    }

    @Test
    fun `after restarting without network the rules and the link stay`() {
        pair()
        server.close()
        trebello = open()

        runBlocking { trebello.syncIfDue() }

        assertEquals(setOf("game"), apps)
        assertEquals(SyncProblem.NO_CONNECTION, trebello.status.value.problem)
        assertFalse(checkNotNull(trebello.link.value).isRevoked)
    }

    @Test
    fun `no error but device_revoked loses the token or the rules`() {
        pair()

        listOf(
            Answer(401, """{"error":"unauthorized"}"""), Answer(403, """{"error":"lan_only"}"""), Answer(403, """{"error":"blocked"}"""),
            Answer(404, """{"error":"not_found"}"""), Answer(409, """{"error":"devices_unavailable"}"""), Answer(413, """{"error":"too_large"}"""),
            Answer(429, """{"error":"rate_limited"}"""), Answer(500, "oops"), Answer(503, """{"error":"stopping"}"""),
            Answer(200, "<html>portal</html>"), Answer(200, "{"), Answer(200, "{}"), Answer(302, "", mapOf("Location" to "/login")), Answer(204),
        ).forEach {
            sync(it)
            assertEquals("$it", setOf("game"), apps)
            assertFalse("$it", checkNotNull(trebello.link.value).isRevoked)
            assertTrue("$it", trebello.status.value.problem != null)
        }
        sync(state("other"))
        assertEquals(setOf("other"), apps)
        assertNull(trebello.status.value.problem)
    }

    @Test
    fun `a revoked phone forgets the token keeps rules and lock and stops asking`() {
        pair()

        sync(Answer(401, """{"error":"device_revoked"}"""))

        assertTrue(checkNotNull(trebello.link.value).isRevoked)
        assertTrue(box.isDestroyed)
        assertEquals(setOf("game"), apps)
        assertEquals(LockOrder("local"), store.state.value.lock)
        val asked = server.received.size
        sync(state("other"))
        assertEquals(asked, server.received.size)
        trebello = open()
        assertTrue(checkNotNull(trebello.link.value).isRevoked)
    }

    @Test
    fun `a revoked phone can be linked again`() {
        pair()
        sync(Answer(401, """{"error":"device_revoked"}"""))

        assertEquals(PairResult.LINKED, pair(state("again")))

        assertEquals(setOf("again"), apps)
        assertNull(server.received.last().headers["if-none-match"])
    }

    @Test
    fun `when the Keystore loses its key the rules stay and linking again is asked for`() {
        pair()
        box.key++
        val asked = server.received.size

        elapsed += 60_000
        runBlocking { trebello.syncIfDue() }

        assertEquals(asked, server.received.size)

        assertEquals(SyncProblem.TOKEN_LOST, trebello.status.value.problem)
        assertEquals(setOf("game"), apps)
        assertEquals(PairResult.LINKED, pair(state("again")))
        assertNull(trebello.status.value.problem)
    }

    @Test
    fun `a Keystore that cannot save does not leave the phone half linked`() {
        box.isBroken = true

        assertEquals(PairResult.NOT_SAVED, pair())
        assertNull(trebello.link.value)
        assertEquals(setOf("old"), apps)
    }

    @Test
    fun `a Keystore that fails when linking again leaves the previous link working`() {
        pair()
        val previous = trebello.link.value
        val aliases = box.aliases.toSet()
        box.isBroken = true
        server.answer(paired)

        assertEquals(PairResult.NOT_SAVED, runBlocking { trebello.pair(server.address, "ABCDEFGHJK") })

        assertEquals(previous, trebello.link.value)
        assertEquals(aliases, box.aliases)
        box.isBroken = false
        trebello = open()
        sync(state("later"))
        assertEquals(setOf("later"), apps)
        assertNull(trebello.status.value.problem)
    }

    @Test
    fun `linking again deletes the previous key only once the new link is in the disk`() {
        pair()
        val first = box.aliases.single()
        storage.disk.isReadOnly = true
        pair()
        assertTrue(first in box.aliases)
        storage.disk.isReadOnly = false
        pair()

        assertEquals(setOf(checkNotNull(trebello.link.value).keyAlias), box.aliases)
        assertFalse(first in box.aliases)
    }

    @Test
    fun `an answer to the code that arrives after forgetting everything saves nothing and gives the token back`() {
        server.beforeAnswering = { trebello.forget() }
        server.answer(paired, Answer(204))

        assertEquals(PairResult.NOT_SAVED, runBlocking { trebello.pair(server.address, "ABCDEFGHJK") })

        assertNull(trebello.link.value)
        assertTrue(box.isDestroyed)
        assertEquals(setOf("old"), apps)
        assertTrue(listOf(storage.main, storage.backup).none { File(it, "link.json").exists() })
        waitUntil { server.received.size == 2 }
        assertEquals("DELETE /api/devices/v1/me HTTP/1.1", server.received.last().line)
        assertEquals("Bearer $TOKEN", server.received.last().headers["authorization"])
        server.beforeAnswering = {}
        assertEquals(PairResult.LINKED, pair())
    }

    @Test
    fun `every failure of the code has its own result and links nothing`() = runBlocking {
        val results = listOf(
            Answer(400, """{"error":"invalid_code"}"""), Answer(429, """{"error":"rate_limited"}"""), Answer(403, """{"error":"blocked"}"""),
            Answer(200, "<html></html>"), Answer(201, """{"token":"x"}"""), Answer(201, """{"token":7,"device":{"id":"d"},"app":{"name":"n"}}"""),
        ).map {
            server.answer(it)
            trebello.pair(server.address, "ABCDEFGHJK")
        }

        assertEquals(
            listOf(PairResult.WRONG_CODE, PairResult.TOO_MANY_ATTEMPTS) + List(4) { PairResult.UNEXPECTED_ANSWER },
            results,
        )
        assertNull(trebello.link.value)
        server.close()
        assertEquals(PairResult.NO_CONNECTION, trebello.pair(server.address, "ABCDEFGHJK"))
    }

    @Test
    fun `unlinking tells the server destroys the token and keeps rules and lock`() = runBlocking {
        pair()
        server.answer(Answer(204))

        assertTrue(trebello.unlink())

        assertEquals("DELETE /api/devices/v1/me HTTP/1.1", server.received.last().line)
        assertNull(trebello.link.value)
        assertTrue(box.isDestroyed)
        assertEquals(setOf("game"), apps)
        assertEquals(LockOrder("local"), store.state.value.lock)
        assertNull(open().link.value)
    }

    @Test
    fun `without network the phone is unlinked too and says that the server does not know`() = runBlocking {
        pair()
        server.close()

        assertFalse(trebello.unlink())

        assertNull(trebello.link.value)
        assertTrue(box.isDestroyed)
        assertNull(open().link.value)
    }

    @Test
    fun `a state that arrives after unlinking is not applied`() {
        pair()
        server.beforeAnswering = { trebello.forget() }

        sync(state("late"))

        assertEquals(setOf("game"), apps)
        assertNull(trebello.link.value)
    }

    @Test
    fun `the time of the server is not believed when it makes no sense`() {
        pair()
        phone.anchor = null

        sync(Answer(200, """{"serverTime":5000000000,"collections":{}}"""))
        assertNull(phone.anchor)
        sync(Answer(200, """{"serverTime":"now","collections":{}}"""))
        assertNull(phone.anchor)
    }

    @Test
    fun `it does not ask again before its time and asks at once when woken`() = runBlocking {
        pair()
        val loop = launch(Dispatchers.Default) { trebello.run() }
        waitUntil { phone.waits.lastOrNull() == 60_000L }
        val asked = server.received.size

        server.answer(state("woken"))
        trebello.syncSoon()
        waitUntil { apps == setOf("woken") }

        assertEquals(asked + 1, server.received.size)
        phone.isInteractive = false
        trebello.screenTurnedOff()
        waitUntil { phone.waits.last() == 300_000L }
        trebello.forget()
        waitUntil { phone.waits.last() == null }
        assertEquals(asked + 1, server.received.size)
        loop.cancel()
    }

    @Test
    fun `with no link the phone asks nobody and sleeps`() = runBlocking {
        val loop = launch(Dispatchers.Default) { trebello.run() }
        waitUntil { phone.waits.isNotEmpty() }
        Thread.sleep(200)

        assertEquals(listOf<Long?>(null), phone.waits.distinct())
        assertTrue(phone.waits.size < 3)
        assertTrue(server.received.isEmpty())
        loop.cancel()
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(300) { if (condition()) return else Thread.sleep(10) }
        throw AssertionError("It did not happen in time")
    }
}
