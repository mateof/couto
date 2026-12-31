package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.alarm.Alarm
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.monitor.LostModeWatch
import java.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LockedBootWork(
    private val scope: CoroutineScope,
    private val thread: CoroutineDispatcher,
    private val data: LockedBootData,
    private val alarm: Alarm,
    private val isPaused: () -> Boolean,
    private val isInteractive: () -> Boolean,
    private val isInCall: () -> Boolean,
    private val stopService: () -> Unit,
    showScreen: () -> Unit,
    private val pause: suspend (Duration) -> Unit = { delay(it.toMillis()) },
) {
    private val watch = LostModeWatch(showScreen, alarm::lostMode, giveQuiet = {})
    private val current = MutableStateFlow<LostMode?>(null)
    private var work: Job? = null
    private var hasSounded = false

    val lostMode: StateFlow<LostMode?> = current.asStateFlow()

    @Synchronized
    fun run() {
        if (work != null) return
        work = scope.launch(thread) {
            while (isPaused()) pause(CHECK_EVERY)
            soundAlarm()
            launch { alarm.run() }
            pause(SCREEN_DELAY)
            allowScreen()
            while (true) {
                showIfLost()
                pause(CHECK_EVERY)
            }
        }
    }

    fun check() = later(::showIfLost)

    fun screenTurnedOff() = later(watch::screenTurnedOff)

    fun checkAlarm() = later(alarm::check)

    fun quietFor(time: Duration) = later { alarm.quietFor(time) }

    fun endQuiet() = later(alarm::endQuiet)

    fun handOver(store: StateStore) {
        stop()
        data.giveBackTo(store)
    }

    @Synchronized
    fun keepRingingWith(usualAlarm: Alarm) {
        if (hasSounded) usualAlarm.lostMode(isOn = true)
    }

    @Synchronized
    private fun stop() {
        val running = work ?: return
        running.cancel()
        work = null
        current.value = null
        alarm.stop()
        alarm.endQuiet()
        stopService()
    }

    private fun later(action: () -> Unit) {
        scope.launch(thread) { whileRunning(action) }
    }

    @Synchronized
    private fun whileRunning(action: () -> Unit) {
        if (work != null) action()
    }

    private fun soundAlarm() = whileRunning {
        data.begin()
        hasSounded = true
        alarm.lostMode(isOn = true)
    }

    private fun allowScreen() = whileRunning { current.value = data.store.state.value.lostMode }

    @Synchronized
    private fun showIfLost() {
        val lostMode = current.value ?: return
        watch.check(lostMode.id, isInteractive(), isInCall())
    }

    companion object {
        val SCREEN_DELAY: Duration = Duration.ofSeconds(3)
        val CHECK_EVERY: Duration = Duration.ofSeconds(5)
    }
}
