package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.location.Located
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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

    private val panel = Collections.synchronizedMap(LinkedHashMap<String, JSONObject>())
    private var truncated = ""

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
        server.answerState = ::panelState
        server.answerBatch = ::savePanel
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

    private fun panelState(request: Received): Answer {
        val listed = panel.values.filter { it.optJSONObject("data")?.opt("estado") !in setOf("confirmada", "fallida", "caducada") }
        val body = JSONObject(state(*listed.map(JSONObject::toString).toTypedArray()).body).put("truncated", JSONArray("[$truncated]")).toString()
        val etag = "\"${listed.map { it.opt("id") to it.opt("data").toString() }.hashCode()}$truncated\""
        return if (request.headers["if-none-match"] == etag) Answer(304) else Answer(200, body, mapOf("ETag" to etag))
    }

    private fun savePanel(batch: Received): Answer {
        val results = batch.operations.map { operation ->
            val id = operation.optString("id")
            if (id in panel) edit(id, operation.getJSONObject("data").getString("estado"))
            JSONObject().put("ok", true).put("id", id).put("version", panel[id]?.getInt("version") ?: 1)
        }
        return Answer(200, JSONObject().put("results", JSONArray(results)).toString())
    }

    private fun edit(id: String, status: String) {
        val record = checkNotNull(panel[id])
        val data = record.getJSONObject("data")
        if (data.getString("estado") == status) return
        panel[id] = JSONObject(record.toString()).put("version", record.getInt("version") + 1).put("updatedAt", SERVER_TIME).put("data", JSONObject(data.toString()).put("estado", status))
    }

    private fun receive(vararg orders: String) {
        panel.clear()
        orders.forEach { panel[JSONObject(it).get("id").toString()] = JSONObject(it) }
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
    fun `releasing is confirmed even when the phone has already sent all the orders of this minute`() {
        val rings = List(14) { order("sonar", "ring$it", createdAt = SERVER_TIME - 20 + it) }
        receive(*rings.toTypedArray(), order("liberar"))
        waitUntil { phone.actions.size == 10 }

        elapsed += MINUTE + 1_000
        sync()

        waitUntil { "release" in phone.actions }
        waitUntil { trebello.link.value == null }
        assertEquals(listOf("enviada", "confirmada"), statuses())
    }

    @Test
    fun `the answer to where the phone is has the position and the hour is sent too`() {
        phone.located = Located.Found(Position(Instant.ofEpochMilli(SERVER_TIME), 42.1, -8.2, 9), isFresh = true)

        receive(order("ubicar"))

        waitFor("enviada", "confirmada")
        assertSameJson("""{"en":$SERVER_TIME,"lat":42.1,"lon":-8.2,"precision":9,"reciente":true}""", answers().last().getJSONObject("resultado"))
        assertEquals(SERVER_TIME, answers().last().getLong("hechaEn"))
        waitUntil { server.batches.flatMap { it.operations }.any { it.getString("collection") == TRACK } }
        waitUntil { "resultado" !in File(storage.main, "orders.json").readText() }
        receive(order("ubicar"))
        assertEquals(listOf("locate"), phone.actions)
    }

    @Test
    fun `an old position is answered but does not enter the route`() {
        phone.located = Located.Found(Position(Instant.ofEpochMilli(SERVER_TIME - MINUTE), 42.1, -8.2, 9), isFresh = false)

        receive(order("ubicar"))

        waitFor("enviada", "confirmada")
        assertFalse(answers().last().getJSONObject("resultado").getBoolean("reciente"))
        sync()
        assertTrue(server.batches.flatMap { it.operations }.none { it.getString("collection") == TRACK })
        waitUntil { !isPositionSaved() }
    }

    @Test
    fun `when nobody knows where the phone is the order says why`() {
        phone.located = Located.NotFound("ubicacion_apagada")

        receive(order("ubicar"))

        waitFor("enviada", "fallida")
        assertEquals("ubicacion_apagada", answers().last().getString("error"))
    }

    @Test
    fun `a position found after unlinking is thrown away`() {
        val looking = CompletableFuture<Unit>()
        phone.whileActing = { looking.await() }
        phone.located = Located.Found(Position(Instant.ofEpochMilli(SERVER_TIME), 42.1, -8.2, 9), isFresh = true)
        receive(order("ubicar"))
        waitUntil { phone.actions == listOf("locate") }

        trebello.forget()
        looking.complete(Unit)

        Thread.sleep(300)
        assertTrue(storage.main.list().orEmpty().none { it.startsWith("track-") || it.startsWith("orders") })
        assertEquals(emptyList<Outgoing>(), outbox.waiting)
    }

    private val found = Located.Found(Position(Instant.ofEpochMilli(SERVER_TIME), 42.1, -8.2, 9), isFresh = true)

    private fun isPositionSaved() = "42.1" in storage.main.walk().filter(File::isFile).joinToString { it.readText() } || outbox.waiting.any { "42.1" in it.data }

    @Test
    fun `a position found after being revoked is thrown away`() {
        val looking = CompletableFuture<Unit>()
        phone.whileActing = { looking.await() }
        phone.located = found
        receive(order("ubicar"))
        waitUntil { phone.actions == listOf("locate") }

        server.answer(Answer(401, """{"error":"device_revoked"}"""))
        sync()
        looking.complete(Unit)

        Thread.sleep(300)
        assertFalse(isPositionSaved())
        assertTrue(outbox.waiting.none { it.collection == ORDERS })
    }

    @Test
    fun `being revoked forgets the position that was waiting to be sent`() {
        phone.located = found
        phone.whileActing = { server.answerBatch = { Answer(503, "down") } }
        receive(order("ubicar"))
        waitUntil { outbox.waiting.any { it.collection == ORDERS && "resultado" in it.data } }

        elapsed += 60 * MINUTE
        server.answerState = { Answer(401, """{"error":"device_revoked"}""") }
        sync()

        assertTrue(checkNotNull(trebello.link.value).isRevoked)
        waitUntil { !isPositionSaved() }
        assertTrue(outbox.waiting.none { it.collection == ORDERS })
    }

    @Test
    fun `an answer that the server refuses or whose order was deleted is not sent again and its position is forgotten`() {
        phone.located = found.copy(isFresh = false)
        listOf(400, 403, 404).forEach { status ->
            val id = "o$status"
            server.answerBatch = ::savePanel
            phone.whileActing = {
                server.answerBatch = answerEach { """{"ok":false,"status":$status,"error":"no"}""".takeIf { _ -> it.optString("id") == id } }
            }
            receive(order("ubicar", id))
            waitUntil { statuses(id).lastOrNull() == "confirmada" }
            waitUntil { outbox.waiting.none { it.collection == ORDERS } }
            val sent = statuses(id).size

            elapsed += 10 * MINUTE
            panel.clear()
            sync()

            assertEquals(sent, statuses(id).size)
            assertFalse("$status", isPositionSaved())
        }
    }

    @Test
    fun `an order deleted before the phone says that it was received is not done`() {
        server.answerBatch = answerEach { """{"ok":false,"status":404,"error":"not_found"}""".takeIf { _ -> it.getString("collection") == ORDERS } }

        receive(order("sonar"))

        Thread.sleep(300)
        assertTrue(outbox.waiting.none { it.collection == ORDERS })
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `a position that could not be sent in seven days is forgotten`() {
        phone.located = found
        phone.whileActing = { server.answerBatch = { Answer(503, "down") } }
        receive(order("ubicar"))
        waitUntil { outbox.waiting.any { it.collection == ORDERS && "resultado" in it.data } }
        trebello.trackingInEffect()
        assertTrue(isPositionSaved())

        phone.time = Instant.ofEpochMilli(SERVER_TIME) + Duration.ofDays(8)
        trebello.trackingInEffect()

        assertFalse(isPositionSaved())
        server.answerBatch = ::savePanel
        elapsed += 60 * MINUTE
        sync()
        waitUntil { statuses().last() == "fallida" }
        assertEquals("interrumpida", answers().last().getString("error"))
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
    fun `an update that ends with nothing newer is confirmed and one that fails says why`() {
        receive(order("actualizar"))
        waitFor("enviada", "confirmada")

        phone.problem = "modo_perdido"
        receive(order("actualizar", "o2"))

        waitFor("enviada", "fallida", id = "o2")
        assertEquals("modo_perdido", answers("o2").last().getString("error"))
    }

    @Test
    fun `an update that restarts the app is confirmed by the new version and not repeated`() {
        phone.whileUpdating = { CompletableFuture<Unit>().await() }
        receive(order("actualizar"))
        waitUntil { phone.actions == listOf("update") }

        phone.installedVersion = 2000
        phone.time -= Duration.ofSeconds(30)
        restart()
        sync()

        waitFor("enviada", "confirmada")
        assertEquals(SERVER_TIME, answers().last().getLong("hechaEn"))
        assertEquals(listOf("update"), phone.actions)
    }

    @Test
    fun `an update cut before a new version is installed is reported as interrupted`() {
        phone.whileUpdating = { CompletableFuture<Unit>().await() }
        receive(order("actualizar"))
        waitUntil { phone.actions == listOf("update") }

        restart()
        sync()

        waitFor("enviada", "fallida")
        assertEquals("interrumpida", answers().last().getString("error"))
        assertEquals(listOf("update"), phone.actions)
    }

    @Test
    fun `another order cut by an update is not taken for done`() {
        phone.whileActing = { CompletableFuture<Unit>().await() }
        receive(order("sonar"))
        waitUntil { phone.actions == listOf("ring") }

        phone.installedVersion = 2000
        restart()
        sync()

        waitFor("enviada", "fallida")
        assertEquals("interrumpida", answers().last().getString("error"))
    }

    @Test
    fun `an update whose phone is unlinked just before it starts is neither done nor written`() {
        phone.onAwake = { if (statuses().isNotEmpty()) trebello.forget() }

        receive(order("actualizar"))
        waitUntil { trebello.link.value == null }
        Thread.sleep(200)

        assertEquals(emptyList<String>(), phone.actions)
        assertTrue(listOf(storage.main, storage.backup).none { File(it, "orders.json").exists() })
    }

    @Test
    fun `a slow update does not hold the other orders and a second one is not started`() {
        val updating = CompletableFuture<Unit>()
        phone.whileUpdating = { updating.await() }
        receive(order("actualizar"))
        waitUntil { phone.actions == listOf("update") }

        receive(order("actualizar", status = "enviada"), order("actualizar", "o2"), order("sonar", "o3"))

        waitFor("enviada", "fallida", id = "o2")
        assertEquals("en_curso", answers("o2").last().getString("error"))
        waitFor("enviada", "confirmada", id = "o3")
        assertEquals(listOf("enviada"), statuses())
        updating.complete(Unit)
        waitFor("enviada", "confirmada")
        assertEquals(listOf("update", "ring"), phone.actions)
    }

    @Test
    fun `an update is not started when the disk cannot remember which version it started from`() {
        receive(order("sonar", "before"))
        waitFor("enviada", "confirmada", id = "before")
        phone.onVersionRead = { storage.disk.isReadOnly = true }

        receive(order("actualizar"))

        waitFor("enviada", "fallida")
        assertEquals("sin_guardar", answers().last().getString("error"))
        assertEquals(listOf("ring"), phone.actions)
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
        sync()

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

        server.answerBatch = ::savePanel
        sync()

        waitUntil { phone.actions == listOf("release") }
    }

    @Test
    fun `an order that the server does not let the phone answer is not done`() {
        server.answerBatch = answerEach { """{"ok":false,"status":403,"error":"forbidden"}""".takeIf { _ -> it.getString("collection") == ORDERS } }

        receive(order("liberar"))

        waitUntil { statuses().isNotEmpty() }
        Thread.sleep(200)
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `no order that the server refuses is done or stays in memory however many there are`() {
        server.answerBatch = answerEach { """{"ok":false,"status":403,"error":"forbidden"}""".takeIf { _ -> it.getString("collection") == ORDERS } }
        val orders = List(90) { order(listOf("liberar", "sonar", "informar")[it % 3], "o$it") }

        receive(*orders.toTypedArray())
        repeat(5) {
            elapsed += 1_000
            sync()
        }

        assertTrue(orders.indices.all { statuses("o$it") == listOf("enviada") })
        assertTrue(outbox.waiting.none { it.collection == ORDERS })
        Thread.sleep(300)
        assertEquals(emptyList<String>(), phone.actions)
        assertFalse(JSONObject(File(storage.main, "orders.json").readText()).getJSONArray("orders").let { list -> List(list.length(), list::getJSONObject) }.any { it.isNull("answer") })
    }

    @Test
    fun `an order withdrawn before the phone could answer is neither done nor written over`() {
        listOf("liberar", "sonar", "informar").forEach { type ->
            server.answerBatch = { Answer(500, "oops") }
            receive(order(type, type))
            waitUntil { statuses(type).isNotEmpty() }
            edit(type, "caducada")
            server.batches.clear()
            server.answerBatch = ::savePanel

            sync()
            sync()

            Thread.sleep(200)
            assertEquals(type, emptyList<String>(), statuses(type))
            assertEquals(type, emptyList<String>(), phone.actions)
            assertEquals("caducada", panel.getValue(type).getJSONObject("data").getString("estado"))
        }
    }

    @Test
    fun `an order already done is confirmed even when the list no longer shows it`() {
        receive(order("sonar", "first"))
        waitFor("enviada", "confirmada", id = "first")
        server.answerBatch = { Answer(500, "oops") }
        receive(order("sonar", "first"))
        assertEquals(listOf("confirmada"), outbox.waiting.filter { it.collection == ORDERS }.map { JSONObject(it.data).getString("estado") })
        server.batches.clear()
        server.answerBatch = ::savePanel

        receive()

        waitFor("confirmada", id = "first")
    }

    @Test
    fun `an answer that does not say the version of the order does not let it be done`() {
        listOf("liberar", "sonar", "informar").forEach { type ->
            server.answerBatch = answerEach { """{"ok":true,"id":"$type"}""".takeIf { _ -> it.getString("collection") == ORDERS } }

            receive(order(type, type))

            waitFor("enviada", "caducada", id = type)
            Thread.sleep(200)
            assertEquals(type, emptyList<String>(), phone.actions)
        }
    }

    @Test
    fun `an order withdrawn while the phone was off is not written over when it starts again`() {
        server.answerBatch = { Answer(500, "oops") }
        receive(order("liberar"))
        waitUntil { statuses().isNotEmpty() }
        edit("o1", "caducada")
        server.batches.clear()
        server.answerBatch = ::savePanel

        restart()
        sync()
        sync()

        Thread.sleep(200)
        assertEquals(emptyList<String>(), statuses())
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `an order withdrawn just before the phone says that it was received is not done`() {
        server.answerBatch = { batch ->
            if ("enviada" in batch.body) edit("o1", "caducada")
            savePanel(batch)
        }

        receive(order("liberar"))

        waitFor("enviada", "caducada")
        Thread.sleep(200)
        assertEquals(emptyList<String>(), phone.actions)
        assertEquals("caducada", panel.getValue("o1").getJSONObject("data").getString("estado"))
    }

    @Test
    fun `an order withdrawn while it waits its turn is not done`() {
        val ringing = CompletableFuture<Unit>()
        phone.whileActing = { ringing.await() }
        receive(order("sonar", "first", createdAt = SERVER_TIME - 1), order("liberar", "second"))
        waitUntil { phone.actions == listOf("ring") }

        edit("second", "caducada")
        sync()
        ringing.complete(Unit)

        waitFor("enviada", "confirmada", id = "first")
        Thread.sleep(200)
        assertEquals(listOf("enviada"), statuses("second"))
        assertEquals(listOf("ring"), phone.actions)
    }

    @Test
    fun `releasing waits until a later reading still shows the order`() {
        listOf(Answer(500, "oops"), Answer(304), Answer(200, "{}"), state().let { it.copy(body = it.body.replace("\"truncated\":[]", "\"truncated\":[\"ordenes\"]")) }).forEachIndexed { index, answer ->
            val id = "o$index"
            server.answerBatch = { batch ->
                if ("enviada" in batch.body) server.unprepared = answer.also { server.answerState = null }
                savePanel(batch)
            }
            receive(order("liberar", id))
            waitUntil { "enviada" in statuses(id) }
            sync()
            Thread.sleep(200)
            assertEquals("$answer", emptyList<String>(), phone.actions)

            elapsed += 25 * 60 * MINUTE
            sync()
            server.answerState = ::panelState
            sync()
            waitFor("enviada", "caducada", id = id)
            assertEquals("$answer", emptyList<String>(), phone.actions)
        }
    }

    @Test
    fun `releasing is confirmed even when the state has not changed since the phone last read it`() {
        server.answerBatch = { batch ->
            savePanel(batch)
            Answer(500, "the answer was lost")
        }
        receive(order("liberar"))
        waitUntil { statuses().isNotEmpty() }
        sync()
        assertEquals(emptyList<String>(), phone.actions)

        server.answerBatch = ::savePanel
        sync()
        sync()

        waitUntil { phone.actions == listOf("release") }
    }

    @Test
    fun `a reading older than the answer of the phone does not confirm the release`() {
        val old = state(order("liberar"))
        server.answerBatch = { batch -> savePanel(batch).also { server.answerState = { old } } }
        receive(order("liberar"))
        waitUntil { "enviada" in statuses() }
        sync()
        Thread.sleep(200)
        assertEquals(emptyList<String>(), phone.actions)

        server.answerState = ::panelState
        sync()

        waitUntil { phone.actions == listOf("release") }
    }

    @Test
    fun `an interrupted order that a truncated list does not show is not written over`() {
        phone.whileActing = { CompletableFuture<Unit>().await() }
        receive(order("liberar"))
        waitUntil { phone.actions == listOf("release") }
        edit("o1", "caducada")
        truncated = "\"ordenes\""
        server.batches.clear()

        restart()
        sync()
        sync()

        Thread.sleep(200)
        assertEquals(emptyList<String>(), statuses())
        assertEquals("caducada", panel.getValue("o1").getJSONObject("data").getString("estado"))
    }

    @Test
    fun `answering an order does not give it more time`() {
        server.answerBatch = { batch ->
            savePanel(batch)
            Answer(500, "the answer was lost")
        }
        receive(order("liberar", createdAt = SERVER_TIME - 23 * 60 * MINUTE))
        waitUntil { statuses().isNotEmpty() }
        sync()

        elapsed += 61 * MINUTE
        server.answerBatch = ::savePanel
        sync()

        waitUntil { "caducada" in statuses() }
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `a truncated list that still shows the order lets it be released and one that hides another withdraws nothing`() {
        truncated = "\"ordenes\""
        server.answerBatch = { Answer(500, "oops") }
        receive(order("liberar"))
        waitUntil { statuses().isNotEmpty() }
        server.answer(state().let { it.copy(body = it.body.replace("\"truncated\":[]", "\"truncated\":[\"ordenes\"]")) })
        sync()
        server.answerBatch = ::savePanel

        sync()

        waitUntil { phone.actions == listOf("release") }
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
    fun `an order that was not sent before being revoked fails after linking the same phone again`() {
        server.answerBatch = { Answer(503, "down") }
        receive(order("sonar"))
        waitUntil { statuses().isNotEmpty() }
        elapsed += 5 * MINUTE
        server.answer(Answer(401, """{"error":"device_revoked"}"""))
        sync()
        assertTrue(checkNotNull(trebello.link.value).isRevoked)
        server.batches.clear()
        server.answerBatch = ::savePanel

        server.answer(Answer(201, """{"token":"tbd_app.other","device":{"id":"d1"},"app":{"name":"Couto"},"lanUrl":null,"serverTime":$SERVER_TIME}"""))
        assertEquals(PairResult.LINKED, runBlocking { trebello.pair(server.address, "ABCDEFGHJK") })

        waitFor("fallida")
        assertEquals("interrumpida", answers().single().getString("error"))
        assertEquals(emptyList<String>(), phone.actions)
    }

    @Test
    fun `orders of a later version are left as they are and strange ones do nothing`() {
        val strange = listOf(
            order("formatear", "a"), order("liberar", "b", validity = "\"mucha\""), order("liberar", "c", validity = 0), order("liberar", "d", status = "hecha"),
            """{"id":"e","updatedAt":$SERVER_TIME,"data":null}""", """{"id":7,"updatedAt":$SERVER_TIME,"data":{"tipo":"liberar"}}""", """{"id":"g","updatedAt":$SERVER_TIME,"data":{"tipo":"liberar","pedidaEn":$SERVER_TIME,"vigencia":600,"estado":"creada"}}""",
            """{"id":"f","data":{"tipo":"liberar","pedidaEn":$SERVER_TIME,"vigencia":600,"estado":"creada"}}""", "null", "[]",
        )
        val all = state(order("desinstalar", "y"), *strange.toTypedArray(), order("sonar"))
        server.answerState = { all }
        sync()

        waitUntil { "confirmada" in statuses() }
        assertEquals(setOf("o1"), server.batches.flatMap { it.operations }.filter { it.getString("collection") == ORDERS }.map { it.getString("id") }.toSet())
        assertEquals(listOf("ring"), phone.actions)
        assertTrue(trebello.status.value.misunderstood.none { "/y" in it })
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
