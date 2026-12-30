package io.github.mateof.couto.monitor

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import io.github.mateof.couto.engine.ActivityChange

private const val ACTIVITY_DESTROYED = 24

sealed interface UsageEvent {
    val wallMillis: Long

    data class Activity(override val wallMillis: Long, val app: String, val name: String, val change: ActivityChange) : UsageEvent
    data class Screen(override val wallMillis: Long, val isOn: Boolean) : UsageEvent
    data class Power(override val wallMillis: Long) : UsageEvent
}

interface UsageLog {
    val hasAccess: Boolean

    fun between(fromMillis: Long, toMillis: Long): List<UsageEvent>
}

interface DeviceClock {
    val wallMillis: Long
    val offsetMillis: Long
    val elapsedMillis: Long
    val bootCount: Int
    val isScreenOn: Boolean
}

class SystemUsageLog(private val context: Context) : UsageLog {
    private val usageStats = context.getSystemService(UsageStatsManager::class.java)
    private val appOps = context.getSystemService(AppOpsManager::class.java)

    override val hasAccess: Boolean
        get() = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED

    override fun between(fromMillis: Long, toMillis: Long): List<UsageEvent> {
        val events = usageStats.queryEvents(fromMillis, toMillis)
        val event = UsageEvents.Event()
        return buildList {
            while (events.getNextEvent(event)) event.toUsageEvent()?.let(::add)
        }
    }

    private fun UsageEvents.Event.toUsageEvent(): UsageEvent? = when (eventType) {
        UsageEvents.Event.ACTIVITY_RESUMED -> activity(ActivityChange.RESUMED)
        UsageEvents.Event.ACTIVITY_PAUSED -> activity(ActivityChange.PAUSED)
        UsageEvents.Event.ACTIVITY_STOPPED -> activity(ActivityChange.STOPPED)
        ACTIVITY_DESTROYED -> activity(ActivityChange.DESTROYED)
        UsageEvents.Event.SCREEN_INTERACTIVE -> UsageEvent.Screen(timeStamp, isOn = true)
        UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageEvent.Screen(timeStamp, isOn = false)
        UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> UsageEvent.Power(timeStamp)
        else -> null
    }

    private fun UsageEvents.Event.activity(change: ActivityChange) =
        UsageEvent.Activity(timeStamp, packageName, className.orEmpty(), change)
}

class SystemDeviceClock(private val context: Context, private val time: TimeSource) : DeviceClock {
    private val power = context.getSystemService(PowerManager::class.java)

    override val wallMillis: Long
        get() = System.currentTimeMillis()

    override val offsetMillis: Long
        get() = time.offsetMillis

    override val elapsedMillis: Long
        get() = SystemClock.elapsedRealtime()

    override val bootCount: Int
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)

    override val isScreenOn: Boolean
        get() = power.isInteractive
}
