package io.github.mateof.couto.monitor

import android.os.Build
import android.os.SystemClock
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.engine.isClockSuspicious
import io.github.mateof.couto.engine.trustedMillis
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class TimeSource {
    @Volatile
    private var networkAnchor: ClockAnchor? = null

    @Volatile
    private var serverAnchor: ClockAnchor? = null

    private val anchor: ClockAnchor?
        get() = networkAnchor ?: serverAnchor

    val isSuspicious: Boolean
        get() = isClockSuspicious(anchor, System.currentTimeMillis(), SystemClock.elapsedRealtime())

    val offsetMillis: Long
        get() = millis() - System.currentTimeMillis()

    fun instant(): Instant = Instant.ofEpochMilli(millis())

    fun now(): ZonedDateTime = instant().atZone(ZoneId.systemDefault())

    fun refresh() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        networkAnchor = try {
            ClockAnchor(SystemClock.currentNetworkTimeClock().millis(), SystemClock.elapsedRealtime())
        } catch (_: DateTimeException) {
            networkAnchor
        }
    }

    fun learn(anchor: ClockAnchor) {
        serverAnchor = anchor
    }

    private fun millis() = trustedMillis(anchor, System.currentTimeMillis(), SystemClock.elapsedRealtime())
}
