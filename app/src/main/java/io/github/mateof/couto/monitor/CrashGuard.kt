package io.github.mateof.couto.monitor

import android.content.Context
import android.os.Process
import io.github.mateof.couto.data.JsonFile
import io.github.mateof.couto.data.getOrNull
import java.time.Duration
import kotlin.system.exitProcess
import org.json.JSONArray
import org.json.JSONObject

class CrashGuard(context: Context, private val onRepeatedFailures: () -> Unit) {
    private val file = JsonFile(context, "crashes.json")
    private var crashes = file.read()?.toCrashes() ?: Crashes()

    fun install() {
        Thread.setDefaultUncaughtExceptionHandler { _, _ ->
            try {
                record(System.currentTimeMillis())
            } finally {
                endProcessWithoutDialog()
            }
        }
    }

    fun isLockReleased(): Boolean = crashes.isLockReleased(System.currentTimeMillis())

    private fun endProcessWithoutDialog() {
        Process.killProcess(Process.myPid())
        exitProcess(CRASH_EXIT_CODE)
    }

    private fun record(now: Long) {
        crashes = crashes.afterCrash(now)
        file.write(crashes.toJson())
        if (crashes.releasedAtMillis == now) onRepeatedFailures()
    }

    private companion object {
        const val CRASH_EXIT_CODE = 10
    }
}

data class Crashes(val recentMillis: List<Long> = emptyList(), val releasedAtMillis: Long? = null) {
    fun afterCrash(now: Long): Crashes {
        val recent = recentMillis.filter { now - it in 0..WINDOW_MILLIS } + now
        return if (recent.size >= CRASHES_TO_RELEASE) Crashes(releasedAtMillis = now) else copy(recentMillis = recent)
    }

    fun isLockReleased(now: Long): Boolean =
        releasedAtMillis != null && now - releasedAtMillis in 0 until RELEASED_MILLIS

    private companion object {
        const val CRASHES_TO_RELEASE = 3
        val WINDOW_MILLIS = Duration.ofMinutes(5).toMillis()
        val RELEASED_MILLIS = Duration.ofMinutes(30).toMillis()
    }
}

private fun Crashes.toJson() = JSONObject()
    .put("recent", JSONArray(recentMillis))
    .put("releasedAt", releasedAtMillis)

private fun JSONObject.toCrashes(): Crashes {
    val recent = getJSONArray("recent")
    return Crashes(List(recent.length(), recent::getLong), getOrNull("releasedAt", JSONObject::getLong))
}
