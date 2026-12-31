package io.github.mateof.couto.control

import android.content.Context
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.Opening
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.InForce
import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.engine.grantExtra
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.monitor.WatchdogJob
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.DeviceRelease
import io.github.mateof.couto.policy.LockScreenMessage
import io.github.mateof.couto.policy.ReleaseResult
import io.github.mateof.couto.policy.ReleaseStep
import io.github.mateof.couto.policy.lockReleaseSteps
import io.github.mateof.couto.update.UpdateJob
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ParentControl(private val context: Context) {
    private val app = context.couto

    suspend fun completeSetup(pin: String, recoveryCode: String): Boolean = withContext(Dispatchers.Default) {
        app.catalog.refresh()
        val isSaved = app.pinVault.save(pin, recoveryCode) && app.store.update {
            it.copy(isSetUp = true, inventory = AppInventory(known = app.catalog.controllable))
        }
        if (isSaved) {
            app.releaseReport.show(ReleaseStatus.None)
            BaseRestrictions(context).apply()
            app.monitor.evaluateSoon()
        } else {
            app.store.clear()
            app.pinVault.clear()
        }
        isSaved
    }

    fun changeRules(change: (RuleSet) -> RuleSet) {
        check(app.trebello.link.value == null) { "The rules are changed in Trebello" }
        app.store.update { it.copy(rules = change(it.rules), areRulesLost = false) }
        app.monitor.evaluateSoon()
    }

    fun acknowledgeLostRules() {
        app.store.update { it.copy(areRulesLost = false) }
    }

    fun lock(until: Instant?) {
        app.store.update {
            it.copy(
                lock = LockOrder(UUID.randomUUID().toString(), until),
                lockedHereAt = app.time.instant(),
                unlock = it.unlock.endedByAdmin(),
            )
        }
        app.monitor.evaluateSoon()
    }

    fun open(choice: UnlockChoice, inForce: InForce, isWithCode: Boolean = false) {
        val now = app.time.now()
        app.store.update { it.copy(unlock = it.unlock.open(choice, inForce, it.rules.schedules, now)) }
        app.notices.addOpening(Opening(inForce.mainReason, choice), isWithCode)
        app.monitor.evaluateSoon()
    }

    fun endLostMode(id: String) {
        app.store.update { it.openingLostMode(id) }
        app.notices.addOpening(Opening(LiftedReason.LOST_MODE, UnlockChoice.UntilLockedAgain), isWithCode = false)
        app.monitor.evaluateSoon()
    }

    fun resumeRules() {
        app.store.update { it.copy(unlock = it.unlock.endedByAdmin()) }
        app.monitor.evaluateSoon()
    }

    fun grantExtraTime(target: String?, amount: Duration) {
        val today = app.time.now().toLocalDate()
        app.store.update { it.copy(extra = grantExtra(it.extra, today, target, amount)) }
        app.monitor.evaluateSoon()
    }

    fun release(leavePausedApps: Boolean = false, onFinished: suspend (ReleaseResult) -> Unit = {}): Job? {
        if (app.releaseReport.isRunning) return null
        app.releaseReport.show(ReleaseStatus.Running)
        return app.scope.launch(app.monitor.dispatcher) {
            app.updating { stop() }
            val result = deviceRelease().run(leavePausedApps)
            when (result) {
                is ReleaseResult.StillPaused -> {
                    app.releaseReport.show(ReleaseStatus.StillPaused(result.apps))
                    app.monitor.appsChanged()
                    onFinished(result)
                }
                is ReleaseResult.Released -> {
                    onFinished(result)
                    app.forgetEverything()
                    app.releaseReport.show(ReleaseStatus.Done(result.pausedApps, result.pausedByOthers, result.failedSteps.toSet()))
                }
            }
        }
    }

    fun cancelRelease() = app.releaseReport.show(ReleaseStatus.None)

    private fun deviceRelease() = DeviceRelease(
        suspender = app.suspender,
        suspendedByCouto = { app.suspendedApps.read().valueOrNull().orEmpty() },
        steps = {
            lockReleaseSteps(
                stopAlarm = { app.alarm.stop() },
                stopLocation = { app.location.stop() },
                clearLockScreenMessage = { LockScreenMessage(context).show(null) },
                deactivateScreenLock = { ScreenLock(context).deactivate() },
                releaseLauncher = { app.roles.releaseLauncher() },
            ) + BaseRestrictions(context).releaseSteps() + listOf(
                ReleaseStep("watchdog") { WatchdogJob.cancel(context) },
                ReleaseStep("updates") { UpdateJob.cancel(context) },
                ReleaseStep("monitor") { MonitorService.stop(context) },
            )
        },
        clearDeviceOwner = ::clearDeviceOwner,
        onFailure = { step, error -> Log.e("CoutoRelease", "Could not undo $step", error) },
    )

    @Suppress("DEPRECATION")
    private fun clearDeviceOwner() = DeviceOwner(context).policies.clearDeviceOwnerApp(context.packageName)
}
