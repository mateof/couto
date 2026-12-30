package io.github.mateof.couto.monitor

import android.os.Process
import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.valueOrNull
import java.time.Duration
import kotlin.system.exitProcess
import org.json.JSONArray
import org.json.JSONObject

class CrashGuard(
    storage: Storage,
    private val now: () -> Long,
    private val releaseLock: () -> Unit,
    private val reportRepeatedFailures: () -> Unit,
) {
    private val file = storage.file("crashes.json", Format(Crashes::toJson, JSONObject::toCrashes))
    private val crashes by lazy { CurrentCrashes(file.read().valueOrNull() ?: Crashes()) }

    fun install() {
        Thread.setDefaultUncaughtExceptionHandler { _, _ ->
            try {
                record()
            } finally {
                endProcessWithoutDialog()
            }
        }
    }

    fun isLockReleased(): Boolean = crashes.value.isLockReleased(now())

    fun record() {
        val moment = now()
        crashes.value = crashes.value.afterCrash(moment)
        val isReleased = crashes.value.releasedAtMillis == moment
        if (isReleased) releaseLock()
        val isCounted = file.save(crashes.value)
        if (!isReleased && !isCounted) releaseLock()
        if (isReleased || !isCounted) reportRepeatedFailures()
    }

    fun forget() {
        crashes.value = Crashes()
    }

    private fun endProcessWithoutDialog() {
        Process.killProcess(Process.myPid())
        exitProcess(CRASH_EXIT_CODE)
    }

    private class CurrentCrashes(@Volatile var value: Crashes)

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
