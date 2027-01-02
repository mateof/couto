package io.github.mateof.couto.policy

import io.github.mateof.couto.data.StoredFile
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.lock.LockScreenControl

private const val RETRY_REJECTED_MILLIS = 10 * 60 * 1000L

data class AppliedChange(
    val blocked: Set<String>,
    val rejected: Set<String>,
    val unchangedRoles: Set<String>,
    val isScreenLockApplied: Boolean,
    val hasFailedStep: Boolean,
)

class PolicyApplier(
    private val suspender: AppSuspender,
    private val screenLock: LockScreenControl,
    private val roles: RoleFallback,
    private val file: StoredFile<Set<String>>,
    private val elapsedMillis: () -> Long,
    private val onFailure: (Throwable) -> Unit,
) {
    private var suspended: Set<String>? = null
    private var rejected = emptySet<String>()
    private var rejectedAtMillis = 0L

    fun apply(decision: Decision, canLockScreen: Boolean): AppliedChange {
        val mustLock = decision.screenLock != null && canLockScreen
        val blocked = decision.blockedApps.keys
        val replaceable = decision.blockedApps.filterValues { it != BlockReason.SCREEN_LOCKED }.keys
        val isLauncherReleased = !mustLock || succeeds(roles::releaseLauncher)
        val isLockApplied = succeeds { applyScreenLock(decision, mustLock) }
        val first = applySuspension(blocked)
        val unchangedRoles = roles.moveAwayFrom(replaceable, isScreenLocked = mustLock)
        val second = applySuspension(blocked)
        return AppliedChange(
            blocked = first.blocked + second.blocked,
            rejected = first.rejected + second.rejected,
            unchangedRoles = unchangedRoles,
            isScreenLockApplied = isLockApplied,
            hasFailedStep = !isLauncherReleased || !isLockApplied || !first.isApplied || !second.isApplied,
        )
    }

    fun forgetApplied() {
        suspended = null
        rejected = emptySet()
    }

    private fun applyScreenLock(decision: Decision, mustLock: Boolean) {
        when {
            mustLock && !screenLock.isLockedWith(decision.lockAllowedApps) ->
                screenLock.activate(decision.lockAllowedApps)
            !mustLock && screenLock.hasRemains -> screenLock.deactivate()
        }
    }

    private fun applySuspension(blocked: Set<String>): Suspension {
        var result = Suspension()
        val isApplied = succeeds { result = suspendOnly(blocked - roles.neededApps()) }
        return result.copy(isApplied = isApplied)
    }

    private fun suspendOnly(wanted: Set<String>): Suspension {
        val known = suspended
        val toResume = (known ?: suspender.suspended()) - wanted
        val waiting = if (elapsedMillis() - rejectedAtMillis < RETRY_REJECTED_MILLIS) rejected else emptySet()
        val toBlock = wanted - known.orEmpty() - waiting
        if (known != null && toResume.isEmpty() && toBlock.isEmpty()) return Suspension()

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
        return Suspension(blocked = toBlock - refused, rejected = refused)
    }

    private fun succeeds(step: () -> Unit): Boolean = try {
        step()
        true
    } catch (error: RuntimeException) {
        onFailure(error)
        false
    }

    private data class Suspension(
        val blocked: Set<String> = emptySet(),
        val rejected: Set<String> = emptySet(),
        val isApplied: Boolean = true,
    )
}
