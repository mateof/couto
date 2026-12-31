package io.github.mateof.couto.lockedboot

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.mateof.couto.BuildConfig
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.alarm.Alarm
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.alarm.PhoneWaker
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.lock.CurrentCall
import io.github.mateof.couto.monitor.CrashGuard
import io.github.mateof.couto.monitor.LostModeWatch
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

fun lockedBootGuard(storage: Storage, version: Int, now: () -> Long) =
    CrashGuard(storage, version, now, releaseLock = {}, reportRepeatedFailures = {}, crashesToRelease = 2)

class LockedBoot(private val context: Context, storage: Storage, speaker: AlarmSpeaker, private val scope: CoroutineScope) {
    val data = LockedBootData(storage)
    val crashGuard = lockedBootGuard(storage, BuildConfig.VERSION_CODE, System::currentTimeMillis)

    private val power = context.getSystemService(PowerManager::class.java)
    private val currentCall = CurrentCall(context)
    private val phoneWaker = PhoneWaker(context) { alarm.check() }
    val alarm: Alarm = Alarm(data.store, speaker, currentCall::isActive, SystemClock::elapsedRealtime, phoneWaker::wakeIn) {
        Log.e("CoutoAlarm", "The alarm could not sound before the first unlock", it)
    }
    private val watch = LostModeWatch(::showScreen, alarm::lostMode, giveQuiet = {})
    private val current = MutableStateFlow<LostMode?>(null)
    private var work: Job? = null

    val lostMode: StateFlow<LostMode?> = current.asStateFlow()

    fun startIfLost() {
        if (data.store.state.value.lostMode == null || !DeviceOwner(context).isActive) return
        ContextCompat.startForegroundService(context, Intent(context, LockedBootService::class.java))
    }

    @Synchronized
    fun run() {
        if (work != null) return
        work = scope.launch(Dispatchers.Main) {
            while (crashGuard.isLockReleased()) delay(CHECK_MILLIS)
            soundAlarm()
            launch(Dispatchers.Default) { alarm.run() }
            delay(SCREEN_DELAY_MILLIS)
            allowScreen()
            while (true) {
                check()
                delay(CHECK_MILLIS)
            }
        }
    }

    @Synchronized
    fun check() {
        val lostMode = current.value ?: return
        watch.check(lostMode.id, power.isInteractive, currentCall.isActive())
    }

    fun screenTurnedOff() = watch.screenTurnedOff()

    @Synchronized
    fun stop() {
        val running = work ?: return
        running.cancel()
        work = null
        current.value = null
        alarm.stop()
        alarm.endQuiet()
        context.stopService(Intent(context, LockedBootService::class.java))
    }

    @Synchronized
    private fun soundAlarm() {
        if (work == null) return
        data.begin()
        alarm.lostMode(isOn = true)
    }

    @Synchronized
    private fun allowScreen() {
        if (work != null) current.value = data.store.state.value.lostMode
    }

    private fun showScreen() {
        context.startActivity(Intent(context, LostBeforeUnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private companion object {
        val SCREEN_DELAY_MILLIS = Duration.ofSeconds(3).toMillis()
        val CHECK_MILLIS = Duration.ofSeconds(5).toMillis()
    }
}
