package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.TestStorage
import java.time.Duration
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {
    private val test = TestStorage()
    private var elapsed = 0L
    private var outbox = open()

    private fun open() = Outbox(test.open()) { elapsed }

    private fun put(collection: String, key: String, value: Any = 1) = outbox.put(collection, key, JSONObject().put("value", value))

    private fun batch() = outbox.nextBatch(first = null)

    private fun send(): List<Outgoing> = batch().also { outbox.settle(it, emptyMap()) }

    @Test
    fun `only the last value of each key waits`() {
        repeat(3) { put(STATUS, LATEST, it) }
        put(USAGE, "2026-03-09")
        put(USAGE, "2026-03-10")

        assertEquals(listOf(STATUS to LATEST, USAGE to "2026-03-09", USAGE to "2026-03-10"), batch().map { it.collection to it.key })
        assertEquals("""{"value":2}""", batch().first().data)
    }

    @Test
    fun `it sends the key the status the requests and then the rest`() {
        listOf(INVENTORY, USAGE, NOTICES, REQUESTS, STATUS).forEach { put(it, "one") }

        assertEquals(
            listOf(KEYS, STATUS, REQUESTS, NOTICES, USAGE, INVENTORY),
            outbox.nextBatch(Outgoing(KEYS, LATEST, "{}")).map { it.collection },
        )
    }

    @Test
    fun `a batch has at most 25 operations and 64 KiB`() {
        repeat(30) { put(USAGE, "$it") }
        assertEquals(25, send().size)
        assertEquals(5, send().size)

        repeat(5) { put(USAGE, "$it", "ñ".repeat(10_000)) }
        val batch = batch()

        assertEquals(3, batch.size)
        assertTrue(batchBody(batch).toString().encodeToByteArray().size <= 64 * 1024)
    }

    @Test
    fun `ten notices a minute do not stop the others`() {
        repeat(12) { put(NOTICES, "$it") }
        put(INVENTORY, LATEST)

        assertEquals((0..9).map { "$it" } + LATEST, send().map { it.key })
        put(STATUS, LATEST)
        assertEquals(listOf(STATUS), send().map { it.collection })
        assertEquals(60_000L, outbox.waitMillis())
        elapsed += 60_000
        assertEquals(listOf("10", "11"), send().map { it.key })
        assertNull(outbox.waitMillis())
    }

    @Test
    fun `a value that changes while it is being sent is sent again`() {
        put(STATUS, LATEST, "old")
        val sent = batch()
        put(STATUS, LATEST, "new")
        outbox.settle(sent, emptyMap())

        assertEquals("""{"value":"new"}""", batch().single().data)
    }

    @Test
    fun `what waits survives the end of the process also with a full disk`() {
        put(NOTICES, "one")
        test.disk.isFull = true
        put(REQUESTS, "two")

        assertEquals(outbox.waiting, open().waiting)
        assertEquals(2, open().waiting.size)
    }

    @Test
    fun `what was refused does not wait and is remembered`() {
        put(NOTICES, "one")
        put(STATUS, LATEST)

        outbox.settle(emptyList(), mapOf(batch().first { it.collection == NOTICES } to "invalid"))

        assertEquals(listOf(STATUS), outbox.waiting.map { it.collection })
        assertEquals(listOf(Refusal(NOTICES, "one", "invalid")), open().refusals.value)
    }

    @Test
    fun `months without network keep the newest and fit in the file`() {
        val long = "x".repeat(300)
        repeat(700) { put(NOTICES, "n$it", long) }
        repeat(60) { put(USAGE, "u$it", long) }
        repeat(80) { put(REQUESTS, "r$it", long) }

        val kept = open().waiting.groupBy { it.collection }.mapValues { (_, items) -> items.size to items.last().key }
        assertEquals(mapOf(NOTICES to (500 to "n699"), USAGE to (30 to "u59"), REQUESTS to (50 to "r79")), kept)
    }

    @Test
    fun `a pause is never longer than an hour`() {
        put(STATUS, LATEST)
        outbox.pause(STATUS, Duration.ofDays(9))

        assertEquals(emptyList<Outgoing>(), batch())
        assertEquals(Duration.ofHours(1).toMillis(), outbox.waitMillis())
    }

    @Test
    fun `clearing leaves nothing in the disk`() {
        put(NOTICES, "secret")
        outbox.clear()

        assertEquals(emptyList<Outgoing>(), open().waiting)
        assertTrue(listOf(test.main, test.backup).flatMap { it.walk().filter { file -> file.isFile } }.none { "secret" in it.readText() })
    }

    @Test
    fun `a damaged queue starts empty and keeps working`() {
        test.damage("outbox.json", test.main)
        outbox = open()
        put(NOTICES, "one")

        assertEquals(1, open().waiting.size)
    }
}
