package io.github.mateof.couto.location

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.trebello.TRACK
import io.github.mateof.couto.trebello.assertSameJson
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLogTest {
    private val test = TestStorage()
    private val start = Instant.parse("2026-03-10T17:20:00Z")
    private var track = open()

    private fun open() = TrackLog(test.open()) { ZoneId.of("Europe/Madrid") }

    private fun at(moment: Instant) = Position(moment, 42.123456, -8.654321, 12)

    private fun points(index: Int = 0) = JSONObject(track.waiting()[index].data).getJSONArray("puntos").length()

    private fun hours() = track.waiting().map { it.key.substringBeforeLast("-") }

    private fun trackFiles() = test.main.list().orEmpty().filter { it.startsWith("track-") }

    @Test
    fun `each local hour is sent whole with the names of the contract and the newest goes first`() {
        track.add(at(start))
        track.add(at(start.plusSeconds(60)))
        track.add(at(start.plusSeconds(3_600)))

        assertEquals(listOf("2026-03-10T19", "2026-03-10T18"), hours())
        assertTrue(track.waiting().all { Regex("""\d{4}-\d\d-\d\dT\d\d-[a-z0-9]{6,}""").matches(it.key) })
        assertTrue(track.waiting().all { it.collection == TRACK })
        val hour = JSONObject(track.waiting().last().data)
        assertEquals("2026-03-10", hour.getString("dia"))
        assertSameJson("""{"en":${start.toEpochMilli()},"lat":42.123456,"lon":-8.654321,"precision":12}""", hour.getJSONArray("puntos").getJSONObject(0))
        assertEquals(2, points(1))
    }

    @Test
    fun `an hour keeps its key while it grows and after restarting and starting again gives it another`() {
        track.add(at(start))
        val key = track.waiting().single().key
        track.settle(track.waiting())
        track = open()
        track.add(at(start.plusSeconds(60)))
        assertEquals(key, track.waiting().single().key)

        track.clear()
        track.add(at(start.plusSeconds(120)))

        assertNotEquals(key, track.waiting().single().key)
    }

    @Test
    fun `what was not sent is still waiting after restarting and what was sent is not`() {
        track.add(at(start))
        track.settle(track.waiting())
        track.add(at(start.plusSeconds(3_600)))

        track = open()

        assertEquals(listOf("2026-03-10T19"), hours())
        assertEquals(start.plusSeconds(3_600), track.last?.at)
        track.settle(track.waiting())
        assertFalse(open().hasWaiting)
    }

    @Test
    fun `a position that arrives while the hour is being sent waits for the next time`() {
        track.add(at(start))
        val sending = track.waiting()
        track.add(at(start.plusSeconds(60)))

        track.settle(sending)

        assertEquals(2, points())
    }

    @Test
    fun `the hour that repeats in autumn keeps the positions of both`() {
        track.add(at(Instant.parse("2026-10-25T00:30:00Z")))
        track.settle(track.waiting())
        track.add(at(Instant.parse("2026-10-25T01:30:00Z")))

        assertEquals("2026-10-25T02", hours().single())
        assertEquals(2, points())
    }

    @Test
    fun `an hour never grows beyond what fits in a batch`() {
        repeat(700) { track.add(at(start.plusMillis(it.toLong()))) }

        assertEquals(600, points())
        assertTrue(track.waiting().single().data.length < 60 * 1024)
        assertEquals(start.plusMillis(699), track.last?.at)
    }

    @Test
    fun `positions are kept seven days and the files do not pile up`() {
        repeat(20 * 24) {
            val now = start + Duration.ofHours(it.toLong())
            track.add(at(now))
            track.forgetOld(now)
        }

        assertEquals(7 * 24 + 1, track.waiting().size)
        assertEquals(7 * 24 + 1, trackFiles().size)
        track.forgetOld(start + Duration.ofDays(60))
        assertNull(track.last)
        assertEquals(emptyList<String>(), trackFiles())
    }

    @Test
    fun `clearing leaves nothing on the disk`() {
        track.add(at(start))

        track.clear()

        assertEquals(emptyList<String>(), trackFiles())
        assertFalse(track.hasWaiting || open().hasWaiting)
    }

    @Test
    fun `with little room the hour that is already on the disk keeps growing and survives a restart`() {
        repeat(8) { track.add(at(start.plusSeconds(it * 60L))) }
        track.settle(track.waiting())
        test.disk.room = { 1024 * 1024 }

        track.add(at(start.plusSeconds(480)))
        track = open()
        track.add(at(start.plusSeconds(540)))

        assertEquals(10, points())
    }

    @Test
    fun `an hour that does not fit on the disk leaves the reserve of the rules alone`() {
        val storage = test.open()
        track = TrackLog(storage) { ZoneId.of("Europe/Madrid") }
        storage.saveUnsaved()
        track.add(at(start))
        test.disk.isFull = true

        track.add(at(start.plusSeconds(60)))
        storage.saveUnsaved()

        assertEquals(2, points())
        assertTrue("reserve" in test.main.list().orEmpty())
        test.disk.isFull = false
        storage.saveUnsaved()
        track = open()
        assertEquals(2, points())
    }

    @Test
    fun `without room the positions wait in memory and do not use the reserve of the rules`() {
        val storage = test.open()
        track = TrackLog(storage) { ZoneId.of("Europe/Madrid") }
        storage.saveUnsaved()
        test.disk.room = { 1024 * 1024 }

        track.add(at(start))

        assertEquals(1, points())
        assertEquals(emptyList<String>(), trackFiles())
        assertFalse(storage.hasUnsavedChanges.value)
        assertTrue("reserve" in test.main.list().orEmpty())
    }
}
