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
import io.github.mateof.couto.lock.CurrentCall
import io.github.mateof.couto.monitor.CrashGuard
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher

fun lockedBootGuard(storage: Storage, version: Int, now: () -> Long) =
    CrashGuard(storage, version, now, releaseLock = {}, reportRepeatedFailures = {}, crashesToRelease = 2)

class LockedBoot(private val context: Context, storage: Storage, speaker: AlarmSpeaker, scope: CoroutineScope) {
    val data = LockedBootData(storage)
    val crashGuard = lockedBootGuard(storage, BuildConfig.VERSION_CODE, System::currentTimeMillis)

    private val power = context.getSystemService(PowerManager::class.java)
    private val currentCall = CurrentCall(context)
    private val phoneWaker = PhoneWaker(context) { work.checkAlarm() }
    private val alarm = Alarm(data.store, speaker, currentCall::isActive, SystemClock::elapsedRealtime, phoneWaker::wakeIn) {
        Log.e("CoutoAlarm", "The alarm could not sound before the first unlock", it)
    }
    val work: LockedBootWork = LockedBootWork(
        scope = scope,
        thread = Executors.newSingleThreadExecutor { Thread(it, "couto-locked-boot") }.asCoroutineDispatcher(),
        data = data,
        alarm = alarm,
        isPaused = crashGuard::isLockReleased,
        isInteractive = power::isInteractive,
        isInCall = currentCall::isActive,
        stopService = { context.stopService(Intent(context, LockedBootService::class.java)) },
        showScreen = ::showScreen,
    )

    fun startIfLost() {
        if (data.store.state.value.lostMode == null || !DeviceOwner(context).isActive) return
        ContextCompat.startForegroundService(context, Intent(context, LockedBootService::class.java))
    }

    private fun showScreen() {
        context.startActivity(Intent(context, LostBeforeUnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
