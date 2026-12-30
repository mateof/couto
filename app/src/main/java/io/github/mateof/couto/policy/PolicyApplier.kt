package io.github.mateof.couto.policy

import android.content.Context
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.lock.ScreenLock

data class AppliedChange(val blocked: Set<String>, val rejected: Set<String>)

class PolicyApplier(context: Context) {
    private val suspender = PackageSuspender(context)
    private val screenLock = ScreenLock(context)
    private var suspended: Set<String>? = null

    fun apply(decision: Decision, apps: Set<String>, canLockScreen: Boolean): AppliedChange {
        applyScreenLock(decision, canLockScreen)
        return applySuspension(decision.blockedApps.keys, apps)
    }

    fun forgetApplied() {
        suspended = null
    }

    private fun applyScreenLock(decision: Decision, canLockScreen: Boolean) {
        val mustLock = decision.screenLock != null && canLockScreen
        when {
            mustLock && !screenLock.isLockedWith(decision.lockAllowedApps) ->
                screenLock.activate(decision.lockAllowedApps)
            !mustLock && screenLock.isActive -> screenLock.deactivate()
        }
    }

    private fun applySuspension(wanted: Set<String>, apps: Set<String>): AppliedChange {
        val current = (suspended ?: suspender.suspended()) intersect apps
        val toBlock = wanted - current
        val rejected = suspender.setSuspended(toBlock, true)
        val stillSuspended = suspender.setSuspended(current - wanted, false)
        suspended = (current intersect wanted) + (toBlock - rejected) + stillSuspended
        return AppliedChange(blocked = toBlock - rejected, rejected = rejected)
    }
}
