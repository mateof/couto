package io.github.mateof.couto.debug

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.UnlockChoice
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking

class DebugCommandService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val control by lazy { ParentControl(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY
        handler.postDelayed(
            {
                thread {
                    Log.i(TAG, "${intent.action}: ${execute(intent)}")
                    stopSelf(startId)
                }
            },
            intent.getIntExtra("delaySeconds", 0) * 1000L,
        )
        return START_NOT_STICKY
    }

    private fun execute(intent: Intent): Any? {
        val app = intent.getStringExtra("app")
        val minutes = intent.getIntExtra("minutes", 0)
        return when (intent.action) {
            "state" -> couto.store.state.value
            "snapshot" -> couto.monitor.snapshot.value
            "notices" -> couto.notices.notices.value.map { "${it.type.key}:${it.app}:${it.opening}:${it.createdAt}" }
            "notices-add" -> repeat(intent.getIntExtra("count", 1)) { couto.notices.add(NoticeType.PIN_FAILURES) }
            "essentials" -> couto.catalog.essential
            "controllable" -> couto.catalog.controllable
            "setup" -> runBlocking { control.completeSetup(intent.getStringExtra("pin")!!, intent.getStringExtra("code")!!) }
            "rules-clear" -> control.changeRules { RuleSet() }
            "limit" -> control.changeRules { it.copy(appLimits = it.appLimits + (app!! to DailyLimit(minutes, minutes))) }
            "total" -> control.changeRules { it.copy(totalLimit = DailyLimit(minutes, minutes)) }
            "access" -> control.changeRules {
                it.copy(apps = it.apps + (app!! to AppAccess.valueOf(intent.getStringExtra("access")!!)))
            }
            "schedule" -> control.changeRules { it.copy(schedules = listOf(schedule(intent))) }
            "extra" -> control.grantExtraTime(app, Duration.ofMinutes(minutes.toLong()))
            "lock" -> control.lock(null)
            "receive-lock" -> receiveLock(intent.getStringExtra("id")!!)
            "unlock" -> control.open(UnlockChoice.UntilLockedAgain, couto.monitor.snapshot.value!!.decision.inForce)
            "release" -> control.release()
            "refuse-resume" -> (application as DebugCoutoApp).refusedApp = app
            "break-speaker" -> (application as DebugCoutoApp).isSpeakerBroken = intent.getBooleanExtra("isBroken", true)
            "release-status" -> couto.releaseReport.status.value
            "abandon" -> abandon()
            "update-server" -> (application as DebugCoutoApp).updateServer = intent.getStringExtra("url")
            "update-check" -> runBlocking { couto.updating { check() } }
            "update-now" -> runBlocking { couto.updating { updateNow() } }
            "update-soon" -> couto.updateSoon()
            "update-status" -> couto.updater?.status?.value
            "update-crash" -> (application as DebugCoutoApp).crashingVersion = intent.getIntExtra("versionCode", 0)
            "locked-crash" -> (application as DebugCoutoApp).crashesBeforeUnlock = intent.getIntExtra("count", 1)
            "crash" -> handler.post { error("Crash requested over adb") }
            else -> "unknown command"
        }
    }

    private fun receiveLock(id: String) {
        couto.store.update { it.copy(lock = LockOrder(id)) }
        couto.monitor.evaluateSoon()
    }

    private fun schedule(intent: Intent) = Schedule(
        id = "debug",
        name = "Dormir",
        kind = ScheduleKind.DOWNTIME,
        days = DayOfWeek.entries.toSet(),
        start = LocalTime.parse(intent.getStringExtra("start")),
        end = LocalTime.parse(intent.getStringExtra("end")),
        allowedApps = intent.getStringExtra("app")?.split(",").orEmpty().toSet(),
    )

    @Suppress("DEPRECATION")
    private fun abandon() = DeviceOwner(this).policies.clearDeviceOwnerApp(packageName)

    private companion object {
        const val TAG = "CoutoDebug"
    }
}
