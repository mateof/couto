package io.github.mateof.couto.policy

import io.github.mateof.couto.data.StoredFile
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.lock.LockScreenControl

private const val RETRY_REJECTED_MILLIS = 10 * 60 * 1000L

data class AppliedChange(val blocked: Set<String>, val rejected: Set<String>)

class PolicyApplier(
    private val suspender: AppSuspender,
    private val screenLock: LockScreenControl,
    private val roles: RoleFallback,
    private val file: StoredFile<Set<String>>,
    private val elapsedMillis: () -> Long,
) {
    private var suspended: Set<String>? = null
    private var rejected = emptySet<String>()
    private var rejectedAtMillis = 0L

    fun apply(decision: Decision, canLockScreen: Boolean): AppliedChange {
        val mustLock = decision.screenLock != null && canLockScreen
        roles.moveAwayFrom(decision.blockedApps.keys, isScreenLocked = mustLock)
        applyScreenLock(decision, mustLock)
        return applySuspension(decision.blockedApps.keys)
    }

    fun forgetApplied() {
        suspended = null
        rejected = emptySet()
    }

    private fun applyScreenLock(decision: Decision, mustLock: Boolean) {
        when {
            mustLock && !screenLock.isLockedWith(decision.lockAllowedApps) ->
                screenLock.activate(decision.lockAllowedApps)
            !mustLock && screenLock.isActive -> screenLock.deactivate()
        }
    }

    private fun applySuspension(wanted: Set<String>): AppliedChange {
        val known = suspended
        val toResume = (known ?: suspender.suspended()) - wanted
        val waiting = if (elapsedMillis() - rejectedAtMillis < RETRY_REJECTED_MILLIS) rejected else emptySet()
        val toBlock = wanted - known.orEmpty() - waiting
        if (known != null && toResume.isEmpty() && toBlock.isEmpty()) return AppliedChange(emptySet(), emptySet())

        if (toBlock.isNotEmpty()) file.save(known.orEmpty() + toBlock)
        val refused = suspender.setSuspended(toBlock, true)
        val stillSuspended = suspender.setSuspended(toResume, false)
        if (toBlock.isNotEmpty()) {
            rejected = (waiting intersect wanted) + refused
            rejectedAtMillis = elapsedMillis()
        }
        val current = (known.orEmpty() intersect wanted) + (toBlock - refused) + stillSuspended
        suspended = current
        file.save(current)
        return AppliedChange(blocked = toBlock - refused, rejected = refused)
    }
}
