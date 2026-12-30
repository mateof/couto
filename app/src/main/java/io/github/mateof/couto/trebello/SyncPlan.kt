package io.github.mateof.couto.trebello

import java.time.Duration

class SyncPlan(private val elapsedMillis: () -> Long, private val random: () -> Double) {
    private var dueAt = 0L
    private var allowedFrom = 0L
    private var failures = 0
    private var isAskedAgain = false

    val waitMillis: Long
        @Synchronized get() = (maxOf(dueAt, allowedFrom) - elapsedMillis()).coerceAtLeast(0)

    @Synchronized
    fun askNow() {
        dueAt = elapsedMillis()
        isAskedAgain = true
    }

    @Synchronized
    fun restart() {
        allowedFrom = 0
        failures = 0
        askNow()
    }

    @Synchronized
    fun sleep() {
        dueAt = maxOf(dueAt, elapsedMillis() + SLEEPING_MILLIS)
    }

    @Synchronized
    fun started() {
        isAskedAgain = false
    }

    @Synchronized
    fun succeeded(isInteractive: Boolean, waitingMillis: Long? = null) {
        failures = 0
        val usual = interval(isInteractive)
        finish(waitingMillis?.coerceIn(SHORTEST_WAIT_MILLIS, usual) ?: usual)
    }

    @Synchronized
    fun failed(isInteractive: Boolean, retryAfter: Duration?) {
        val longest = (FIRST_RETRY_MILLIS shl failures.coerceAtMost(MOST_DOUBLINGS)).coerceAtMost(LONGEST_RETRY_MILLIS)
        failures++
        val retry = longest / 2 + (longest / 2 * random()).toLong()
        val asked = retryAfter?.toMillis()?.coerceAtMost(LONGEST_ASKED_WAIT_MILLIS) ?: 0
        allowedFrom = elapsedMillis() + asked
        finish(if (isInteractive) retry else maxOf(retry, SLEEPING_MILLIS))
    }

    private fun finish(delay: Long) {
        dueAt = elapsedMillis() + if (isAskedAgain) 0 else delay
    }

    private fun interval(isInteractive: Boolean) = if (isInteractive) AWAKE_MILLIS else SLEEPING_MILLIS

    private companion object {
        const val SHORTEST_WAIT_MILLIS = 1_000L
        const val AWAKE_MILLIS = 60_000L
        const val SLEEPING_MILLIS = 5 * 60_000L
        const val FIRST_RETRY_MILLIS = 30_000L
        const val LONGEST_RETRY_MILLIS = 15 * 60_000L
        const val MOST_DOUBLINGS = 5
        const val LONGEST_ASKED_WAIT_MILLIS = 60 * 60_000L
    }
}
