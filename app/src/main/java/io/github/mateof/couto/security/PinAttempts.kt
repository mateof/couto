package io.github.mateof.couto.security

import java.time.Duration
import java.time.Instant

data class BootTime(val bootCount: Int, val elapsed: Duration, val clock: Instant)

data class PinAttempts(
    val failures: Int = 0,
    val lastFailure: BootTime = BootTime(0, Duration.ZERO, Instant.EPOCH),
) {
    val attemptsLeft: Int
        get() = (FREE_ATTEMPTS - failures).coerceAtLeast(1)

    val isLockout: Boolean
        get() = failures >= FREE_ATTEMPTS

    fun afterFailure(now: BootTime) = PinAttempts(failures + 1, now)

    fun asLockout() = copy(failures = failures.coerceAtLeast(FREE_ATTEMPTS))

    fun lockRemaining(now: BootTime): Duration {
        val waited = if (now.bootCount == lastFailure.bootCount) {
            now.elapsed - lastFailure.elapsed
        } else {
            maxOf(now.elapsed, Duration.between(lastFailure.clock, now.clock))
        }
        return (lockDuration() - waited).coerceAtLeast(Duration.ZERO)
    }

    private fun lockDuration(): Duration {
        if (!isLockout) return Duration.ZERO
        val doublings = (failures - FREE_ATTEMPTS).coerceAtMost(MAX_DOUBLINGS)
        return FIRST_LOCK.multipliedBy(1L shl doublings).coerceAtMost(LONGEST_LOCK)
    }

    companion object {
        fun withOneLeft() = PinAttempts(FREE_ATTEMPTS - 1)

        private const val FREE_ATTEMPTS = 5
        private const val MAX_DOUBLINGS = 7
        private val FIRST_LOCK: Duration = Duration.ofSeconds(30)
        private val LONGEST_LOCK: Duration = Duration.ofHours(1)
    }
}
