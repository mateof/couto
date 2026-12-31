package io.github.mateof.couto.location

import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.Tracking
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationSharingTest {
    private class TestSwitch : LocationSwitch {
        override var isGranted = false
        override var isOn = true
        var isGrantRefused = false
        var isStuck = false
        var grants = 0
        var beforeTurning: (Boolean) -> Unit = {}

        override fun grant() {
            grants++
            if (!isGrantRefused) isGranted = true
        }

        override fun turn(isOn: Boolean) {
            beforeTurning(isOn)
            if (!isStuck) this.isOn = isOn
        }
    }

    private class TestSource : PositionSource {
        var found: Position? = null
        var asked = 0
        var whileLocating: suspend () -> Unit = {}
        override var lastKnown: Position? = null

        override suspend fun current(): Position? {
            asked++
            whileLocating()
            return found
        }
    }

    private var now = Instant.parse("2026-03-10T17:00:00Z")
    private val fresh = Position(now, 42.0, -8.0, 10)
    private val older = Position(now.minusSeconds(900), 43.0, -8.0, 10)
    private val tracking = Tracking("7fa1", Duration.ofMinutes(1))
    private val storage = TestStorage()
    private val switch = TestSwitch()
    private val source = TestSource()
    private val asked = mutableListOf<Instant>()
    private var services = 0
    private var store = StateStore(storage.open()) { false }
    private var sharing = open()

    private fun open() = LocationSharing(store, switch, source, { now }, { services++ }, asked::add)

    private fun restart() {
        store = StateStore(storage.open()) { false }
        sharing = open()
    }

    private fun locate(recorded: Position? = null) = runBlocking { sharing.locate { recorded } }

    @Test
    fun `without anything asked the permission is not granted and the location is not touched`() {
        switch.isOn = false

        repeat(3) { sharing.refresh(null) }

        assertEquals(listOf(0, 0, 0), listOf(switch.grants, services, source.asked))
        assertFalse(switch.isOn)
        assertEquals("no_disponible", sharing.permission)
    }

    @Test
    fun `following grants the permission once and shows the service until it ends`() {
        sharing.refresh(tracking)
        sharing.isServiceShown = true
        sharing.refresh(tracking)

        assertEquals(1, switch.grants)
        assertEquals(1, services)
        assertEquals("ok", sharing.permission)
        assertNull(sharing.appliedTracking)
        sharing.recorded = tracking
        assertEquals("7fa1", sharing.appliedTracking)

        sharing.refresh(null)

        assertFalse(sharing.sharing.value.isActive)
        assertNull(sharing.appliedTracking)
    }

    @Test
    fun `the route of a lost phone that nobody asked for is not confirmed as asked`() {
        store.update { it.copy(lostMode = LostMode("7fa1")) }
        sharing.refresh(tracking)
        sharing.recorded = tracking
        assertNull(sharing.appliedTracking)

        store.update { it.copy(lostMode = LostMode("other")) }
        assertEquals("7fa1", sharing.appliedTracking)
    }

    @Test
    fun `a location that was off is turned on while following and off again at the end also after restarting`() {
        switch.isOn = false
        sharing.refresh(tracking)
        assertTrue(switch.isOn)

        restart()
        sharing.refresh(tracking)
        assertTrue(switch.isOn)
        sharing.refresh(null)

        assertFalse(switch.isOn)
        switch.isOn = true
        sharing.refresh(null)
        assertTrue(switch.isOn)
    }

    @Test
    fun `that the location was off is remembered before turning it on`() {
        switch.isOn = false
        var wasRemembered = false
        switch.beforeTurning = { isOn -> if (isOn) wasRemembered = StateStore(storage.open()) { false }.state.value.isLocationBorrowed }

        sharing.refresh(tracking)

        assertTrue(wasRemembered)
    }

    @Test
    fun `releasing the phone while it looks for its position stops looking`() {
        source.lastKnown = older
        source.whileLocating = {
            sharing.stop()
            delay(60_000)
        }

        val located = runBlocking { withTimeoutOrNull(5_000) { sharing.locate { older } } }

        assertEquals(Located.NotFound("interrumpida"), located)
        assertFalse(sharing.sharing.value.isActive)
    }

    @Test
    fun `a request is in sight until twelve hours after it was first seen with the phone open`() {
        val askedAt = now
        val seenAt = askedAt + Duration.ofDays(3)
        locate()
        assertEquals(askedAt, store.state.value.askedLocationToShow(seenAt))

        now = seenAt
        sharing.requestSeen()
        now = seenAt + Duration.ofHours(6)
        sharing.requestSeen()

        restart()
        assertEquals(askedAt, store.state.value.askedLocationToShow(seenAt + Duration.ofHours(11)))
        assertNull(store.state.value.askedLocationToShow(seenAt + Duration.ofHours(12)))
        locate()
        assertEquals(now, store.state.value.askedLocationToShow(now + Duration.ofDays(3)))
    }

    @Test
    fun `a location that was on stays on at the end`() {
        sharing.refresh(tracking)
        sharing.refresh(null)

        assertTrue(switch.isOn)
    }

    @Test
    fun `turning the location off while following turns it on again and leaves it off at the end`() {
        sharing.refresh(tracking)
        switch.isOn = false

        sharing.refresh(tracking)
        assertTrue(switch.isOn)
        sharing.stop()

        assertFalse(switch.isOn)
    }

    @Test
    fun `a missing permission or a location that cannot be turned on is told and nothing is shown`() {
        switch.isGrantRefused = true
        sharing.refresh(tracking)
        sharing.recorded = tracking
        assertEquals("falta", sharing.permission)
        assertNull(sharing.appliedTracking)
        assertEquals(0, services)

        switch.isGranted = true
        switch.isOn = false
        switch.isStuck = true
        sharing.refresh(tracking)
        assertEquals("falta", sharing.permission)

        switch.isOn = true
        assertEquals("ok", sharing.permission)
    }

    @Test
    fun `asking where the phone is tells whoever has it before looking and shows it while it lasts`() {
        source.found = fresh
        switch.isOn = false
        source.whileLocating = {
            assertEquals(listOf(now), asked)
            assertTrue(sharing.sharing.value.isLocating && switch.isOn)
        }

        assertEquals(Located.Found(fresh, isFresh = true), locate(recorded = older))

        assertEquals(listOf(1, 1), listOf(services, source.asked))
        assertFalse(sharing.sharing.value.isActive || switch.isOn)
        restart()
        assertEquals(now, store.state.value.locatedAt)
    }

    @Test
    fun `asking where the phone is does not stop the route`() {
        switch.isOn = false
        sharing.refresh(tracking)

        locate()

        assertEquals(tracking, sharing.sharing.value.tracking)
        assertTrue(switch.isOn)
    }

    @Test
    fun `without a fresh position the newest known one is given and says that it is not recent`() {
        source.lastKnown = older
        assertEquals(Located.Found(older, isFresh = false), locate())
        assertEquals(Located.Found(fresh, isFresh = false), locate(recorded = fresh))
    }

    @Test
    fun `without any position it says why`() {
        assertEquals(Located.NotFound("sin_posicion"), locate())

        switch.isOn = false
        switch.isStuck = true
        assertEquals(Located.NotFound("ubicacion_apagada"), locate())

        switch.isGranted = false
        switch.isGrantRefused = true
        source.lastKnown = older
        assertEquals(Located.NotFound("sin_permiso"), locate())
        assertEquals(1, source.asked)
    }
}
