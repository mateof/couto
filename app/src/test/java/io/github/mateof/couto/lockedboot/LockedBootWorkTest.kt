package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.alarm.Alarm
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.engine.LostMode
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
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
    private inner class Speaker(private val name: String) : AlarmSpeaker {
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
            playing += name
            mostAtOnce = maxOf(mostAtOnce, playing.size)
        }

        override fun stop() {
            playing -= name
        }
    }

    private val main = TestStorage()
    private val copy = TestStorage()
    private val playing: MutableSet<String> = ConcurrentHashMap.newKeySet()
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
    @Volatile private var mostAtOnce = 0
    @Volatile private var now = 1_000_000L

    private val lostMode = LostMode("3c9", "Llama, por favor", "600 000 000")
    private val store = StateStore(main.open()) { false }.apply { update { it.copy(isSetUp = true, lostMode = lostMode) } }
    private val data = LockedBootData(copy.open()).also { it.keep(store.state.value) }
    private val guard = lockedBootGuard(copy.open(), 1) { now }
    private val usualAlarm = Alarm(store, Speaker("usual"), { false }, { 5_000L }, {}, {})
    private val work = LockedBootWork(
        scope = scope,
        thread = worker.asCoroutineDispatcher(),
        data = data,
        alarm = Alarm(data.store, Speaker("locked"), { false }, { 5_000L }, wakeUps::add, {}),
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
        throw AssertionError("$what: playing $playing, events $events, pauses $pauses")
    }

    private fun nextStep() {
        val before = pauses.size
        steps.trySend(Unit)
        eventually("next pause") { pauses.size > before }
        settle()
    }

    private fun ring() {
        work.run()
        eventually("rings") { "locked" in playing && pauses.isNotEmpty() }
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
        assertEquals(emptySet<String>(), playing)
        assertFalse(File(copy.main, "locked-boot.json").exists())

        now += Duration.ofMinutes(30).toMillis()
        steps.trySend(Unit)
        eventually("rings after the pause") { "locked" in playing }
    }

    @Test
    fun `handing over ends the locked work for good and leaves the phone as it was`() {
        ringOnScreen()

        work.handOver(store)

        assertEquals(emptySet<String>(), playing)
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
        assertEquals(emptySet<String>(), playing)
    }

    @Test
    fun `the usual alarm takes over without two alarms at once and the first volume comes back when it is found`() {
        ringOnScreen()

        work.handOver(store)
        work.keepRingingWith(usualAlarm)

        assertEquals(setOf("usual"), playing)
        assertEquals(1, mostAtOnce)
        assertEquals(7, phoneVolume)
        assertEquals(3, store.state.value.alarmVolumeBefore)

        store.update { it.copy(lostMode = null) }
        usualAlarm.lostMode(isOn = false)
        assertEquals(emptySet<String>(), playing)
        assertEquals(3, phoneVolume)
    }

    @Test
    fun `the usual alarm rings after the unlock even if the PIN had silenced the locked one`() {
        ringOnScreen()
        work.quietFor(Duration.ofMinutes(1))
        eventually("quiet") { playing.isEmpty() }

        work.handOver(store)
        work.keepRingingWith(usualAlarm)

        assertEquals(setOf("usual"), playing)
    }

    @Test
    fun `a volume that Android did not give back before the unlock is still given back later`() {
        ringOnScreen()
        isVolumeStuck = true

        work.handOver(store)
        assertEquals(3, store.state.value.alarmVolumeBefore)

        isVolumeStuck = false
        usualAlarm.check()
        assertEquals(3, phoneVolume)
        assertNull(store.state.value.alarmVolumeBefore)
    }

    @Test
    fun `a boot that did not ring before the unlock does not make the usual alarm ring`() {
        work.handOver(store)
        work.keepRingingWith(usualAlarm)

        assertEquals(emptySet<String>(), playing)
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
        eventually("sounds") { "locked" in playing }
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
