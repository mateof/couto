package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val MINUTE = 60_000L

class OrdersTest {
    private val server = FakeServer()
    private val storage = TestStorage()
    private val box = TestBox()
    private val phone = TestPhone()
    private var scope = CoroutineScope(Dispatchers.Default)
    private lateinit var outbox: Outbox
    private lateinit var trebello: Trebello

    @Volatile
    private var elapsed = 0L

    @Before
    fun start() {
        phone.report = phoneReport()
        open()
        server.answer(
            Answer(201, """{"token":"tbd_app.secret","device":{"id":"d1"},"app":{"name":"Couto"},"lanUrl":null,"serverTime":$SERVER_TIME}"""),
            state(),
        )
        server.unprepared = Answer(304)
        assertEquals(PairResult.LINKED, runBlocking { trebello.pair(server.address, "ABCDEFGHJK") })
        scope.launch { trebello.run() }
    }

    @After
    fun close() {
        scope.cancel()
        server.close()
    }

    private fun open() {
        val opened = storage.open()
        val store = StateStore(opened) { false }.apply { update { LocalState(isSetUp = true) } }
        outbox = Outbox(opened) { elapsed }
        trebello = trebelloIn(opened, store, LinkStore(opened, box), outbox, phone) { elapsed }
        phone.onForgotten = trebello::forget
    }

    private fun restart() {
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Default)
        open()
        scope.launch { trebello.run() }
    }

    private fun order(
        type: String,
        id: String = "o1",
        status: String = "creada",
        createdAt: Long = SERVER_TIME,
        askedAt: Long = createdAt,
        validity: Any = 86_400,
    ) = """{"id":"$id","version":1,"updatedAt":$createdAt,"data":{"tipo":"$type","pedidaEn":$askedAt,"vigencia":$validity,"estado":"$status"}}"""

    private fun state(vararg orders: String) = Answer(
        200,
        """{"serverTime":$SERVER_TIME,"truncated":[],"collections":{"dispositivos":[{"id":"d1","version":1,"data":{}}],"reglas":[],"solicitudes":[],
        "ordenes":[${orders.joinToString()}]}}""",
    )

    private fun receive(vararg orders: String) {
        server.answer(state(*orders))
        sync()
    }

    private fun sync() {
        trebello.syncSoon()
        runBlocking { trebello.syncIfDue() }
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(500) { if (condition()) return else Thread.sleep(10) }
        throw AssertionError("It did not happen in time: ${answers()} ${phone.actions}")
    }

    private fun answers(id: String = "o1"): List<JSONObject> = server.batches.flatMap { it.operations }
        .filter { it.getString("collection") == "ordenes" && it.getString("id") == id }
        .onEach { assertEquals("patch", it.getString("op")) }
        .map { it.getJSONObject("data") }

    private fun statuses(id: String = "o1") = answers(id).map { it.getString("estado") }

    private fun waitFor(vararg expected: String, id: String = "o1") {
        waitUntil { statuses(id).lastOrNull() == expected.last() }
        assertEquals(expected.toList(), statuses(id))
    }

    @Test
    fun `ringing is told as received before it starts and as done when it ends`() {
        val ringing = CompletableFuture<Unit>()
        phone.whileActing = { ringing.await() }

        receive(order("sonar"))
        waitUntil { phone.actions == listOf("ring") }
        assertEquals(listOf("enviada"), statuses())
        ringing.complete(Unit)

        waitFor("enviada", "confirmada")
        assertEquals(SERVER_TIME, answers().last().getLong("hechaEn"))
    }

    @Test
    fun `reporting sends a status even when nothing changed`() {
        val before = server.batches.flatMap { it.operations }.count { it.getString("collection") == STATUS }

        receive(order("informar"))
        waitFor("enviada", "confirmada")

        val sent = server.batches.flatMap { it.operations }
        assertTrue(sent.count { it.getString("collection") == STATUS } > before)
        val confirmed = sent.indexOfLast { it.getString("collection") == ORDERS }
        assertTrue(sent.indexOfLast { it.getString("collection") == STATUS } < confirmed)
    }

    @Test
    fun `releasing is confirmed before the token is forgotten and happens once`() {
        receive(order("liberar"))

        waitUntil { trebello.link.value == null && box.isDestroyed }
        assertEquals(listOf("enviada", "confirmada"), statuses())
        assertEquals(listOf("release"), phone.actions)
    }

    @Test
    fun `a release that cannot be finished says why and keeps the link`() {
        phone.problem = "apps_en_pausa"

        receive(order("liberar"))

        waitFor("enviada", "fallida")
        assertEquals("apps_en_pausa", answers().last().getString("error"))
        assertEquals("d1", trebello.link.value?.deviceId)
    }

    @Test
    fun `a release that is already running is not started again`() {
        phone.isReleasing = true

        receive(order("liberar"))

        waitFor("enviada", "fallida")
        assertEquals("en_curso", answers().last().getString("error"))
    }

    @Test
    fun `an order that keeps arriving is done once also after restarting and its answer is sent again`() {
        receive(order("sonar"))
        waitFor("enviada", "confirmada")

        receive(order("sonar"))
        receive(order("sonar", status = "enviada"))
        restart()
        receive(order("sonar"))

        waitUntil { statuses().size == 5 }
        assertEquals(setOf("confirmada"), statuses().drop(1).toSet())
        assertEquals(listOf("ring"), phone.actions)
    }

    @Test
    fun `an order cut in half is reported as interrupted and never done again`() {
        phone.whileActing = { CompletableFuture<Unit>().await() }
        receive(order("liberar"))
        waitUntil { phone.actions == listOf("release") }
        phone.whileActing = {}

        restart()
        receive(order("liberar", status = "enviada"))

        waitFor("enviada", "fallida")
        assertEquals("interrumpida", answers().last().getString("error"))
        assertFalse(answers().last().has("hechaEn"))
        assertEquals(listOf("release"), phone.actions)
    }

    @Test
    fun `an order that another installation received is not done`() {
        receive(order("liberar", status = "enviada"))

        waitFor("fallida")
        assertEquals("interrumpida", answers().last().getString("error"))
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `nothing is done until the server knows that it was received`() {
        server.answerBatch = { Answer(500, "oops") }
        receive(order("liberar"))
        waitUntil { statuses().isNotEmpty() }
        Thread.sleep(200)
        assertEquals(emptyList<String>(), phone.actions)

        server.answerBatch = answerEach { null }
        server.answer(Answer(304))
        sync()

        waitUntil { phone.actions == listOf("release") }
    }

    @Test
    fun `an order that the server does not let the phone answer is not done`() {
        server.answerBatch = answerEach { """{"ok":false,"status":403,"error":"forbidden"}""".takeIf { _ -> it.getString("collection") == ORDERS } }

        receive(order("liberar"))

        waitUntil { "fallida" in statuses() }
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `an expired order is not done and each kind expires on its own time`() {
        val eleven = SERVER_TIME - 11 * MINUTE
        val day = SERVER_TIME - 24 * 60 * MINUTE

        receive(
            order("sonar", "old", createdAt = eleven),
            order("informar", "short", createdAt = SERVER_TIME - 2 * MINUTE, validity = 60),
            order("liberar", "day", createdAt = day),
            order("liberar", "recent", createdAt = eleven),
        )

        listOf("old", "short", "day").forEach { waitFor("caducada", id = it) }
        assertTrue(answers("day").none { it.has("hechaEn") })
        waitUntil { phone.actions == listOf("release") }
        waitUntil { trebello.link.value == null }
        assertEquals(listOf("enviada", "confirmada"), statuses("recent"))
    }

    @Test
    fun `an order that reached the server more than ten minutes after it was asked is late`() {
        receive(
            order("liberar", "late", askedAt = SERVER_TIME - 10 * MINUTE - 1),
            order("sonar", "just", askedAt = SERVER_TIME - 10 * MINUTE),
        )

        waitFor("fallida", id = "late")
        assertEquals("retrasada", answers("late").single().getString("error"))
        waitFor("enviada", "confirmada", id = "just")
        assertEquals(listOf("ring"), phone.actions)
    }

    @Test
    fun `changing the clock of the phone neither revives nor expires an order`() {
        phone.time = Instant.ofEpochMilli(SERVER_TIME) - Duration.ofDays(3)
        receive(order("liberar", "expired", createdAt = SERVER_TIME - 25 * 60 * MINUTE))
        waitFor("caducada", id = "expired")
        assertEquals(emptyList<String>(), phone.actions)

        phone.time = Instant.ofEpochMilli(SERVER_TIME) + Duration.ofDays(3)
        receive(order("sonar", "good"))
        waitFor("enviada", "confirmada", id = "good")
    }

    @Test
    fun `without the time of the server no order is done`() {
        server.answer(Answer(200, JSONObject(state(order("liberar")).body).put("serverTime", "now").toString()))
        sync()

        Thread.sleep(200)
        assertEquals(emptyList<JSONObject>(), answers())
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `an order that waits its turn too long expires`() {
        val ringing = CompletableFuture<Unit>()
        phone.whileActing = { ringing.await() }
        receive(order("sonar", "first"), order("sonar", "second"))
        waitUntil { phone.actions == listOf("ring") }

        elapsed += 10 * MINUTE
        ringing.complete(Unit)

        waitFor("enviada", "caducada", id = "second")
        assertEquals(listOf("ring"), phone.actions)
    }

    @Test
    fun `unlinking drops the orders that were waiting`() {
        val ringing = CompletableFuture<Unit>()
        phone.whileActing = { ringing.await() }
        receive(order("sonar", "first", createdAt = SERVER_TIME - 1), order("liberar", "second"))
        waitUntil { phone.actions == listOf("ring") }

        trebello.forget()
        ringing.complete(Unit)

        Thread.sleep(300)
        assertEquals(listOf("ring"), phone.actions)
        assertEquals(emptyList<Outgoing>(), outbox.waiting)
        assertFalse(File(storage.main, "orders.json").exists())
    }

    @Test
    fun `revoking drops the orders that were waiting`() {
        val ringing = CompletableFuture<Unit>()
        phone.whileActing = { ringing.await() }
        receive(order("sonar", "first", createdAt = SERVER_TIME - 1), order("liberar", "second"))
        waitUntil { phone.actions == listOf("ring") }

        server.answer(Answer(401, """{"error":"device_revoked"}"""))
        sync()
        ringing.complete(Unit)

        Thread.sleep(300)
        assertTrue(checkNotNull(trebello.link.value).isRevoked)
        assertEquals(listOf("ring"), phone.actions)
    }

    @Test
    fun `orders of a later version are left as they are and strange ones do nothing`() {
        val strange = listOf(
            order("formatear", "a"), order("liberar", "b", validity = "\"mucha\""), order("liberar", "c", validity = 0), order("liberar", "d", status = "hecha"),
            """{"id":"e","updatedAt":$SERVER_TIME,"data":null}""", """{"id":7,"updatedAt":$SERVER_TIME,"data":{"tipo":"liberar"}}""",
            """{"id":"f","data":{"tipo":"liberar","pedidaEn":$SERVER_TIME,"vigencia":600,"estado":"creada"}}""", "null", "[]",
        )
        receive(order("ubicar", "x"), order("desinstalar", "y"), order("actualizar", "z"), *strange.toTypedArray(), order("sonar"))

        waitFor("enviada", "confirmada")
        assertEquals(setOf("o1"), server.batches.flatMap { it.operations }.filter { it.getString("collection") == ORDERS }.map { it.getString("id") }.toSet())
        assertEquals(listOf("ring"), phone.actions)
        assertTrue(trebello.status.value.misunderstood.none { "/x" in it || "/y" in it || "/z" in it })
        assertTrue("ordenes/a: tipo" in trebello.status.value.misunderstood)
    }

    @Test
    fun `when the disk cannot remember the order it is not done`() {
        storage.disk.isReadOnly = true

        receive(order("liberar"))

        waitFor("fallida")
        assertEquals("sin_guardar", answers().last().getString("error"))
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `an action that breaks is a failure and the next order still works`() {
        phone.whileActing = { error("broken") }
        receive(order("sonar"))
        waitFor("enviada", "fallida")
        assertEquals("fallo", answers().last().getString("error"))

        phone.whileActing = {}
        receive(order("sonar", "next"))
        waitFor("enviada", "confirmada", id = "next")
        assertNull(trebello.status.value.problem)
    }
}
