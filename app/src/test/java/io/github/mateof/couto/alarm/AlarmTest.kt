package io.github.mateof.couto.alarm

import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.LostMode
import java.time.Duration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmTest {
    private class TestSpeaker : AlarmSpeaker {
        override var isMuted = false
        override val loudest = 7
        override var volume = 3
            set(value) {
                beforeChanging()
                if (!isIgnored) field = value
            }
        var beforeChanging: () -> Unit = {}
        var isPlaying = false
        var isBroken = false
        var isIgnored = false

        override fun play() {
            if (isBroken) error("broken")
            isPlaying = true
        }

        override fun stop() {
            isPlaying = false
        }
    }

    private val storage = TestStorage()
    private val speaker = TestSpeaker()
    private val failures = mutableListOf<Exception>()
    private val wakeUps = mutableListOf<Duration?>()
    private var canWake = true
    private var isInCall = false
    private var elapsed = 5_000L
    private var store = store()
    private var alarm = open()

    private fun store() = StateStore(storage.open()) { false }

    private fun open() = Alarm(store, speaker, { isInCall }, { elapsed }, ::wakePhoneIn, failures::add)

    private fun wakePhoneIn(time: Duration?) {
        if (!canWake) throw SecurityException("exact alarms are not allowed")
        wakeUps += time
    }

    private fun restart() {
        store = store()
        alarm = open()
    }

    private fun lose() {
        store.update { it.copy(lostMode = LostMode("3c9")) }
        alarm.lostMode(isOn = true)
    }

    private fun find() {
        store.update { it.copy(lostMode = null) }
        alarm.lostMode(isOn = false)
    }

    private fun checked() = runBlocking {
        val checking = launch(start = CoroutineStart.UNDISPATCHED) { alarm.run() }
        checking.cancel()
    }

    @Test
    fun `a lost phone sounds as loud as it can and gives the volume back when it is found`() {
        lose()
        assertTrue(speaker.isPlaying)
        assertEquals(7, speaker.volume)

        speaker.volume = 1
        checked()
        assertEquals(7, speaker.volume)

        find()
        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)
        assertNull(store().state.value.alarmVolumeBefore)
    }

    @Test
    fun `the volume is on the disk before it changes and is given back after the process dies`() {
        speaker.beforeChanging = { assertEquals(3, store().state.value.alarmVolumeBefore) }
        lose()
        speaker.beforeChanging = {}

        restart()
        checked()

        assertEquals(3, speaker.volume)
        assertNull(store().state.value.alarmVolumeBefore)
    }

    @Test
    fun `the usual volume is not forgotten while Android ignores giving it back`() {
        lose()
        speaker.isIgnored = true
        restart()
        checked()
        assertEquals(3, store().state.value.alarmVolumeBefore)
        assertEquals(7, speaker.volume)

        speaker.isIgnored = false
        lose()
        find()

        assertEquals(3, speaker.volume)
        assertNull(store().state.value.alarmVolumeBefore)
    }

    @Test
    fun `a silenced phone does not keep trying to give the volume back`() {
        lose()
        speaker.isIgnored = true
        speaker.isMuted = true
        find()

        assertNull(store().state.value.alarmVolumeBefore)
        assertEquals(emptyList<Exception>(), failures)
    }

    @Test
    fun `a phone that is still lost after the process dies does not forget the volume it had`() {
        lose()
        restart()
        lose()

        find()

        assertEquals(3, speaker.volume)
    }

    @Test
    fun `it is quiet during a call and sounds again when it ends`() {
        lose()

        isInCall = true
        checked()
        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)

        isInCall = false
        checked()
        assertTrue(speaker.isPlaying)
    }

    @Test
    fun `it is quiet for a while and comes back alone or as soon as it is told`() {
        lose()

        alarm.quietFor(Duration.ofMinutes(1))
        assertFalse(speaker.isPlaying)
        elapsed += 59_999
        checked()
        assertFalse(speaker.isPlaying)
        elapsed += 1
        checked()
        assertTrue(speaker.isPlaying)

        alarm.quietFor(Duration.ofMinutes(1))
        alarm.endQuiet()
        assertTrue(speaker.isPlaying)
    }

    @Test
    fun `the end of the quiet wakes a sleeping phone and nothing does when the quiet ends before`() {
        lose()

        alarm.quietFor(Duration.ofMinutes(2))
        assertEquals(listOf<Duration?>(Duration.ofMinutes(2)), wakeUps)
        elapsed += 120_000
        alarm.check()
        assertTrue(speaker.isPlaying)

        alarm.quietFor(Duration.ofMinutes(1))
        alarm.endQuiet()
        assertEquals(listOf(Duration.ofMinutes(2), Duration.ofMinutes(1), null), wakeUps)
    }

    @Test
    fun `a phone that does not allow exact alarms is quiet all the same`() {
        canWake = false
        lose()

        alarm.quietFor(Duration.ofMinutes(1))
        assertFalse(speaker.isPlaying)
        alarm.endQuiet()
        assertTrue(speaker.isPlaying)
        assertEquals(2, failures.size)
    }

    @Test
    fun `a lost phone tells that it cannot sound until it does or it is found`() {
        speaker.isBroken = true
        lose()
        assertTrue(alarm.isFailing)

        speaker.isBroken = false
        checked()
        assertFalse(alarm.isFailing)

        speaker.isBroken = true
        checked()
        find()
        assertFalse(alarm.isFailing)
    }

    @Test
    fun `an alarm that Do Not Disturb silences is told and its volume is not taken for the usual one`() {
        speaker.isMuted = true
        lose()
        assertTrue(alarm.isSilenced)
        assertNull(store().state.value.alarmVolumeBefore)
        assertEquals("alarma_silenciada", runBlocking { alarm.ring() })

        speaker.isMuted = false
        checked()
        assertFalse(alarm.isSilenced)
        assertEquals(7, speaker.volume)
        find()
        assertEquals(3, speaker.volume)
    }

    @Test
    fun `ringing gives the volume back when it ends and does not stop the alarm of a lost phone`() = runBlocking {
        val ringing = async(start = CoroutineStart.UNDISPATCHED) { alarm.ring() }
        assertEquals(3, store().state.value.alarmVolumeBefore)
        assertTrue(speaker.isPlaying)
        ringing.cancel()
        ringing.join()
        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)

        lose()
        val another = async(start = CoroutineStart.UNDISPATCHED) { alarm.ring() }
        another.cancel()
        another.join()
        assertTrue(speaker.isPlaying)
        assertEquals(7, speaker.volume)
    }

    @Test
    fun `releasing stops every sound at once and gives the volume back`() = runBlocking {
        lose()
        val ringing = async(start = CoroutineStart.UNDISPATCHED) { alarm.ring() }

        alarm.stop()

        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)
        ringing.cancel()
    }

    @Test
    fun `an alarm that leaves keeps the sound and the volume as they are and wakes nobody later`() {
        lose()
        alarm.quietFor(Duration.ofMinutes(1))
        elapsed += 60_000
        alarm.check()

        alarm.leaveSounding()
        alarm.check()

        assertTrue(speaker.isPlaying)
        assertEquals(7, speaker.volume)
        assertEquals(listOf(Duration.ofMinutes(1), null), wakeUps)
    }

    @Test
    fun `a sound that fails is told and tried again`() = runBlocking {
        speaker.isBroken = true
        val checking = launch { alarm.run() }
        delay(50)
        lose()
        val told = failures.size
        assertTrue(told > 0)
        alarm.quietFor(Duration.ofMinutes(1))
        alarm.endQuiet()
        assertTrue(failures.size > told)

        speaker.isBroken = false
        delay(1_100)

        assertTrue(speaker.isPlaying)
        checking.cancel()
    }

    @Test
    fun `an order to ring that cannot sound is not told as done`() {
        speaker.isBroken = true

        assertThrows(IllegalStateException::class.java) { runBlocking { alarm.ring() } }

        assertTrue(failures.isNotEmpty())
        assertEquals(3, speaker.volume)
    }

    @Test
    fun `a phone that was found with the PIN does not sound again although a check still takes it for lost`() {
        lose()
        alarm.quietFor(Duration.ofMinutes(1))
        store.update { it.openingLostMode("3c9") }

        alarm.endQuiet()
        assertFalse(speaker.isPlaying)
        alarm.lostMode(isOn = true)
        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)
    }

    @Test
    fun `ringing during a call fails without touching the volume`() {
        speaker.beforeChanging = { error("changed") }
        isInCall = true

        assertEquals("en_llamada", runBlocking { withTimeout(500) { alarm.ring() } })

        assertFalse(speaker.isPlaying)
        assertEquals(emptyList<Exception>(), failures)
    }

    @Test
    fun `ringing stops and fails when a call begins`() = runBlocking {
        val ringing = async(start = CoroutineStart.UNDISPATCHED) { alarm.ring() }
        assertTrue(speaker.isPlaying)

        isInCall = true

        assertEquals("en_llamada", withTimeout(3_000) { ringing.await() })
        assertFalse(speaker.isPlaying)
        assertEquals(3, speaker.volume)
    }
}
