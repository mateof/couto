package io.github.mateof.couto.trebello

import java.time.Duration

class SyncPlan(private val elapsedMillis: () -> Long, private val random: () -> Double) {
    private var dueAt = 0L
    private var allowedFrom = 0L
    private var failures = 0
    private var isAskedAgain = false
    private var isFollowing = false
    private var isReadingAsked = true
    private var readingDueAt = 0L

    val waitMillis: Long
        @Synchronized get() = (maxOf(dueAt, allowedFrom) - elapsedMillis()).coerceAtLeast(0)

    @Synchronized
    fun askNow(isToRead: Boolean = true) {
        dueAt = elapsedMillis()
        isReadingAsked = isReadingAsked || isToRead
        isAskedAgain = true
    }

    @Synchronized
    fun askNowUnlessFailing() {
        if (failures == 0) askNow(isToRead = false)
    }

    @Synchronized
    fun restart() {
        allowedFrom = 0
        failures = 0
        askNow()
    }

    @Synchronized
    fun sleep() {
        dueAt = maxOf(dueAt, elapsedMillis() + interval(isInteractive = false))
    }

    @Synchronized
    fun follow(isFollowing: Boolean, isInteractive: Boolean) {
        this.isFollowing = isFollowing
        dueAt = minOf(dueAt, elapsedMillis() + interval(isInteractive))
    }

    @Synchronized
    fun started() {
        isAskedAgain = false
    }

    @Synchronized
    fun takeReading(isInteractive: Boolean): Boolean {
        if (isFollowing && !isReadingAsked && elapsedMillis() < readingDueAt) return false
        isReadingAsked = false
        readingDueAt = elapsedMillis() + interval(isInteractive)
        return true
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
        isReadingAsked = true
        val retry = longest / 2 + (longest / 2 * random()).toLong()
        val asked = retryAfter?.toMillis()?.coerceAtMost(LONGEST_ASKED_WAIT_MILLIS) ?: 0
        allowedFrom = elapsedMillis() + asked
        finish(if (isInteractive) retry else maxOf(retry, SLEEPING_MILLIS))
    }

    private fun finish(delay: Long) {
        dueAt = elapsedMillis() + if (isAskedAgain) 0 else delay
    }

    private fun interval(isInteractive: Boolean) = when {
        isFollowing -> if (isInteractive) FOLLOWING_AWAKE_MILLIS else FOLLOWING_SLEEPING_MILLIS
        else -> if (isInteractive) AWAKE_MILLIS else SLEEPING_MILLIS
    }

    private companion object {
        const val SHORTEST_WAIT_MILLIS = 1_000L
        const val AWAKE_MILLIS = 60_000L
        const val SLEEPING_MILLIS = 5 * 60_000L
        const val FOLLOWING_AWAKE_MILLIS = 5 * 60_000L
        const val FOLLOWING_SLEEPING_MILLIS = 15 * 60_000L
        const val FIRST_RETRY_MILLIS = 30_000L
        const val LONGEST_RETRY_MILLIS = 15 * 60_000L
        const val MOST_DOUBLINGS = 5
        const val LONGEST_ASKED_WAIT_MILLIS = 60 * 60_000L
    }
}
