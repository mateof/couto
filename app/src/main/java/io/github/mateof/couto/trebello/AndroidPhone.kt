package io.github.mateof.couto.trebello

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.engine.ClockAnchor
import java.time.Instant

class AndroidPhone(private val app: CoutoApp) : PhoneSide {
    private val power = app.getSystemService(PowerManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val alarm = PendingIntent.getBroadcast(app, 0, Intent(app, SyncAlarm::class.java), PendingIntent.FLAG_IMMUTABLE)

    override val isInteractive: Boolean
        get() = power.isInteractive

    override fun now(): Instant = app.time.instant()

    override fun describe() = PhoneDescription(
        name = "${Build.MANUFACTURER} ${Build.MODEL}".take(LONGEST_NAME),
        model = Build.MODEL.take(LONGEST_NAME),
        appVersion = checkNotNull(app.packageManager.getPackageInfo(app.packageName, 0).versionName),
    )

    override fun learnTime(anchor: ClockAnchor) = app.time.learn(anchor)

    override fun wakeIn(waitMillis: Long?) {
        if (waitMillis == null || isInteractive) {
            alarms.cancel(alarm)
        } else {
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + waitMillis,
                alarm,
            )
        }
    }

    override fun rulesChanged() = app.monitor.evaluateSoon()

    override fun reportFailure(error: Exception) {
        Log.e("CoutoTrebello", "The synchronization failed", error)
    }

    private companion object {
        const val LONGEST_NAME = 80
    }
}
