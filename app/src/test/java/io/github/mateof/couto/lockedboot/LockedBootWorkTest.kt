package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.alarm.Alarm
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.LostMode
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedBootWorkTest {
    private inner class Speaker : AlarmSpeaker {
        override var isMuted = false
        override val loudest = 7
        override var volume: Int
            get() = phoneVolume
            set(value) {
                threads += threadName()
                if (!isVolumeStuck) phoneVolume = value
            }

        override fun play() {
            threads += threadName()
            beforePlaying()
            if (!isSounding) sounds++
            isSounding = true
        }

        override fun stop() {
            isSounding = false
        }
    }

    private val main = TestStorage()
    private val copy = TestStorage()
    private val threads = CopyOnWriteArrayList<String>()
    private val events = CopyOnWriteArrayList<String>()
    private val pauses = CopyOnWriteArrayList<Duration>()
    private val wakeUps = CopyOnWriteArrayList<Duration?>()
    private val steps = Channel<Unit>(Channel.UNLIMITED)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "locked-boot") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var beforePlaying = {}
    @Volatile private var phoneVolume = 3
    @Volatile private var isVolumeStuck = false
    @Volatile private var isSounding = false
    @Volatile private var sounds = 0
    private val speaker = Speaker()
    @Volatile private var now = 1_000_000L

    private val lostMode = LostMode("3c9", "Llama, por favor", "600 000 000")
    private val store = StateStore(main.open()) { false }.apply { update { it.copy(isSetUp = true, lostMode = lostMode) } }
    private val data = LockedBootData(copy.open()).also { it.keep(store.state.value) }
    private val guard = lockedBootGuard(copy.open(), 1) { now }
    private val usualAlarm = Alarm(store, speaker, { false }, { 5_000L }, {}, {})
    private val lockedAlarm = Alarm(data.store, speaker, { false }, { 5_000L }, wakeUps::add, {})
    private val work = LockedBootWork(
        scope = scope,
        thread = worker.asCoroutineDispatcher(),
        data = data,
        alarm = lockedAlarm,
        isPaused = guard::isLockReleased,
        isInteractive = { true },
        isInCall = { false },
        stopService = { events += "service stopped" },
        showScreen = { events += "shown" },
        pause = {
            pauses += it
            steps.receive()
        },
    )

    @After
    fun close() {
        scope.cancel()
        worker.shutdownNow()
    }

    private fun threadName() = Thread.currentThread().name.substringBefore(" @")

    private fun settle() = worker.submit {}.get(3, TimeUnit.SECONDS)

    private fun eventually(what: String, isTrue: () -> Boolean) {
        repeat(300) {
            if (isTrue()) return
            Thread.sleep(10)
        }
        throw AssertionError("$what: sounding $isSounding, events $events, pauses $pauses")
    }

    private fun nextStep() {
        val before = pauses.size
        steps.trySend(Unit)
        eventually("next pause") { pauses.size > before }
        settle()
    }

    private fun ring() {
        work.run()
        eventually("rings") { isSounding && pauses.isNotEmpty() }
    }

    private fun ringOnScreen() {
        ring()
        nextStep()
        assertEquals(listOf("shown"), events)
    }

    @Test
    fun `it rings at once and the screen waits 3 seconds`() {
        ring()

        assertEquals(listOf(Duration.ofSeconds(3)), pauses)
        assertEquals(emptyList<String>(), events)
        assertNull(work.lostMode.value)

        nextStep()

        assertEquals(listOf("shown"), events)
        assertEquals(lostMode, work.lostMode.value)
    }

    @Test
    fun `after two failures it neither rings nor shows anything until the pause ends`() {
        repeat(2) { guard.record() }
        work.run()
        eventually("pauses") { pauses.isNotEmpty() }
        nextStep()

        assertEquals(setOf(Duration.ofSeconds(5)), pauses.toSet())
        assertFalse(isSounding)
        assertFalse(File(copy.main, "locked-boot.json").exists())

        now += Duration.ofMinutes(30).toMillis()
        steps.trySend(Unit)
        eventually("rings after the pause") { isSounding }
    }

    @Test
    fun `handing over ends the locked work for good and leaves the phone as it was`() {
        ringOnScreen()

        work.handOver(store)
        work.continueWith(usualAlarm, isLost = false)

        assertFalse(isSounding)
        assertEquals(3, phoneVolume)
        assertNull(work.lostMode.value)
        assertEquals(listOf("shown", "service stopped"), events)
        eventually("the loop ends") { scope.coroutineContext.job.children.none() }
        val wakeUpsAtTheEnd = wakeUps.toList()
        work.screenTurnedOff()
        work.check()
        work.checkAlarm()
        work.quietFor(Duration.ofMinutes(1))
        eventually("late requests end") { scope.coroutineContext.job.children.none() }
        assertEquals(listOf("shown", "service stopped"), events)
        assertEquals(wakeUpsAtTheEnd, wakeUps)
        assertFalse(isSounding)
    }

    @Test
    fun `the usual alarm takes over without cutting the sound and the first volume comes back when it is found`() {
        ringOnScreen()

        work.handOver(store)
        assertTrue(isSounding)
        assertEquals(7, phoneVolume)
        work.continueWith(usualAlarm, isLost = true)

        assertTrue(isSounding)
        assertEquals(1, sounds)
        assertEquals(7, phoneVolume)
        assertEquals(3, store.state.value.alarmVolumeBefore)

        store.update { it.copy(lostMode = null) }
        usualAlarm.lostMode(isOn = false)
        assertFalse(isSounding)
        assertEquals(3, phoneVolume)
    }

    @Test
    fun `the usual alarm rings after the unlock even if the PIN had silenced the locked one`() {
        ringOnScreen()
        work.quietFor(Duration.ofMinutes(1))
        eventually("quiet") { !isSounding }

        work.handOver(store)
        work.continueWith(usualAlarm, isLost = true)

        assertTrue(isSounding)
    }

    @Test
    fun `a lost mode opened with the PIN is silent after the unlock and gives the volume back`() {
        ringOnScreen()
        store.update { it.copy(lostMode = null) }

        work.handOver(store)
        work.continueWith(usualAlarm, isLost = true)

        assertFalse(isSounding)
        assertEquals(3, phoneVolume)
    }

    @Test
    fun `a volume that Android did not give back before the unlock is still given back later`() {
        ringOnScreen()
        isVolumeStuck = true

        work.handOver(store)
        work.continueWith(usualAlarm, isLost = false)
        assertEquals(3, store.state.value.alarmVolumeBefore)

        isVolumeStuck = false
        usualAlarm.check()
        assertEquals(3, phoneVolume)
        assertNull(store.state.value.alarmVolumeBefore)
    }

    @Test
    fun `the locked alarm no longer touches the sound once it has handed over`() {
        ringOnScreen()
        work.handOver(store)
        work.continueWith(usualAlarm, isLost = true)

        lockedAlarm.quietFor(Duration.ofMinutes(1))
        lockedAlarm.stop()

        assertTrue(isSounding)
        assertEquals(7, phoneVolume)
    }

    @Test
    fun `a boot that did not ring before the unlock does not make the usual alarm ring`() {
        work.handOver(store)
        work.continueWith(usualAlarm, isLost = true)

        assertFalse(isSounding)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a slow sound does not hold whoever uses the locked work`() {
        val soundCanEnd = CountDownLatch(1)
        beforePlaying = { soundCanEnd.await() }
        val caller = Executors.newSingleThreadExecutor()
        work.run()
        eventually("starts to sound") { threads.isNotEmpty() }

        caller.submit {
            work.check()
            work.screenTurnedOff()
            work.checkAlarm()
            work.quietFor(Duration.ofMinutes(1))
            work.endQuiet()
        }.get(2, TimeUnit.SECONDS)

        soundCanEnd.countDown()
        eventually("sounds") { isSounding }
        assertEquals(setOf("locked-boot"), threads.toSet())
        caller.shutdownNow()
    }

    @Test
    fun `it is shown again after the screen turns off and on`() {
        ringOnScreen()
        nextStep()
        assertEquals(listOf("shown"), events)

        work.screenTurnedOff()
        work.check()

        eventually("shown again") { events.size == 2 }
    }

    @Test
    fun `starting it again does not start a second loop`() {
        ring()
        work.run()
        settle()

        assertEquals(1, pauses.size)
        assertTrue(events.isEmpty())
    }
}
