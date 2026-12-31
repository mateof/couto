package io.github.mateof.couto.trebello

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.R
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.data.lastUnlock
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.location.Located
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.policy.ReleaseResult
import io.github.mateof.couto.ui.setup.BatteryExemption
import java.io.Closeable
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class AndroidPhone(private val app: CoutoApp) : PhoneSide {
    private val power = app.getSystemService(PowerManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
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

    override fun report(): PhoneReport? = app.monitor.snapshot.value?.let { snapshot ->
        reportOf(snapshot, app.notices.notices.value.lastUnlock(), facts(snapshot))
    }

    override fun installedApps(): List<InstalledApp> = app.catalog.installed(app.store.state.value.inventory.unreviewed)

    override fun appName(app: String): String = this.app.catalog.label(app)

    override fun keepAwake(): Closeable {
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "couto:trebello").apply { acquire(LONGEST_AWAKE_MILLIS) }
        return Closeable { if (lock.isHeld) lock.release() }
    }

    override suspend fun ring(): String? = app.alarm.ring()

    override suspend fun refreshReport(): String? {
        val previous = app.monitor.snapshot.value
        app.monitor.evaluateSoon()
        val fresh = withTimeoutOrNull(LONGEST_EVALUATION_MILLIS) { app.monitor.snapshot.first { it != null && it !== previous } }
        return if (fresh == null) "sin_estado" else null
    }

    override suspend fun locate(lastRecorded: () -> Position?): Located = app.location.locate(lastRecorded).also { app.monitor.evaluateSoon() }

    override val installedVersion: Long
        get() = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode

    override suspend fun update(): String? {
        val outcome = app.updating { updateToTheEnd() } ?: return "fallo"
        return problemOf(outcome)
    }

    override suspend fun release(onFinished: suspend (problem: String?) -> Unit): Boolean {
        val release = ParentControl(app).release { onFinished(problemOf(it)) } ?: return false
        release.join()
        return true
    }

    private fun problemOf(result: ReleaseResult): String? = when (result) {
        is ReleaseResult.StillPaused -> "apps_en_pausa"
        is ReleaseResult.Released -> "incompleta".takeIf { result.failedSteps.isNotEmpty() }
    }

    override fun reportFailure(error: Exception) {
        Log.e("CoutoTrebello", "The synchronization failed", error)
    }

    private fun facts(snapshot: DeviceSnapshot): PhoneFacts {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return PhoneFacts(
            appVersion = describe().appVersion,
            android = Build.VERSION.RELEASE,
            model = describe().model,
            battery = battery?.let(::batteryLevel),
            isCharging = battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            network = network(),
            permissions = mapOf(
                "propietario" to permission(DeviceOwner(app).isActive),
                "uso" to permission(snapshot.hasUsageAccess),
                "notificaciones" to permission(notifications.areNotificationsEnabled()),
                "bateria" to permission(BatteryExemption.isGranted(app)),
                "ubicacion" to app.location.permission,
            ),
            problems = problems(snapshot),
            tracking = app.location.appliedTracking,
        )
    }

    private fun permission(isGranted: Boolean) = if (isGranted) "ok" else "falta"

    private fun batteryLevel(battery: Intent): Int? {
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level in 0..scale && scale > 0) level * 100 / scale else null
    }

    private fun network(): String {
        val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities) ?: return "ninguna"
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "movil"
            else -> "otra"
        }
    }

    private fun problems(snapshot: DeviceSnapshot): List<String> {
        val misunderstood = app.trebello.status.value.misunderstood.size
        val refused = app.trebello.refusals.value.size
        return listOfNotNull(
            app.getString(R.string.rules_lost_title).takeIf { snapshot.state.areRulesLost },
            app.getString(R.string.storage_full_title).takeIf { app.storage.hasUnsavedChanges.value },
            app.getString(R.string.alarm_failing).takeIf { app.alarm.isFailing },
            app.getString(R.string.alarm_silenced).takeIf { app.alarm.isSilenced },
            app.getString(R.string.newer_data_title).takeIf { app.storage.hasNewerData.value },
            app.resources.getQuantityString(R.plurals.connection_misunderstood, misunderstood, misunderstood).takeIf { misunderstood > 0 },
            app.resources.getQuantityString(R.plurals.connection_refusals, refused, refused).takeIf { refused > 0 },
        )
    }

    private companion object {
        const val LONGEST_NAME = 80
        const val LONGEST_AWAKE_MILLIS = 60_000L
        const val LONGEST_EVALUATION_MILLIS = 10_000L
    }
}
