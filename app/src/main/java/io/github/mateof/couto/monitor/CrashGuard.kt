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

private const val CRASHES_TO_RELEASE = 3

class CrashGuard(
    storage: Storage,
    private val version: Int,
    private val now: () -> Long,
    private val releaseLock: () -> Unit,
    private val reportRepeatedFailures: () -> Unit,
    private val crashesToRelease: Int = CRASHES_TO_RELEASE,
) {
    private val file = storage.file("crashes.json", Format(Crashes::toJson, JSONObject::toCrashes, migrations = listOf(::withoutLatest)))
    private val crashes by lazy { CurrentCrashes(file.read().valueOrNull()?.takeIf { it.version == version } ?: Crashes(version = version)) }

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

    fun isFailing(): Boolean = crashes.value.isFailing(now())

    fun record() {
        val moment = now()
        crashes.value = crashes.value.afterCrash(moment, crashesToRelease)
        val isReleased = crashes.value.releasedAtMillis == moment
        if (isReleased) releaseLock()
        val isCounted = file.save(crashes.value)
        if (!isReleased && !isCounted) releaseLock()
        if (isReleased || !isCounted) reportRepeatedFailures()
    }

    fun forget() {
        crashes.value = Crashes(version = version)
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

data class Crashes(
    val recentMillis: List<Long> = emptyList(),
    val releasedAtMillis: Long? = null,
    val latestMillis: List<Long> = emptyList(),
    val version: Int? = null,
) {
    fun afterCrash(now: Long, crashesToRelease: Int = CRASHES_TO_RELEASE): Crashes {
        val recent = recentMillis.filter { now - it in 0..WINDOW_MILLIS } + now
        val latest = (latestMillis + now).takeLast(CRASHES_TO_FAIL)
        return if (recent.size >= crashesToRelease) {
            Crashes(releasedAtMillis = now, latestMillis = latest, version = version)
        } else {
            copy(recentMillis = recent, latestMillis = latest)
        }
    }

    fun isLockReleased(now: Long): Boolean =
        releasedAtMillis != null && now - releasedAtMillis in 0 until RELEASED_MILLIS

    fun isFailing(now: Long): Boolean =
        latestMillis.size == CRASHES_TO_FAIL && latestMillis.all { now - it in 0 until FAILING_MILLIS }

    private companion object {
        const val CRASHES_TO_FAIL = 2
        val WINDOW_MILLIS = Duration.ofMinutes(5).toMillis()
        val RELEASED_MILLIS = Duration.ofMinutes(30).toMillis()
        val FAILING_MILLIS = Duration.ofHours(1).toMillis()
    }
}

private fun Crashes.toJson() = JSONObject()
    .put("recent", JSONArray(recentMillis))
    .put("releasedAt", releasedAtMillis)
    .put("latest", JSONArray(latestMillis))
    .put("couto", version)

private fun withoutLatest(crashes: JSONObject): JSONObject = crashes.put("latest", JSONArray())

private fun JSONObject.toCrashes(): Crashes {
    return Crashes(millis("recent"), getOrNull("releasedAt", JSONObject::getLong), millis("latest"), getOrNull("couto", JSONObject::getInt))
}

private fun JSONObject.millis(key: String): List<Long> = getJSONArray(key).let { List(it.length(), it::getLong) }
