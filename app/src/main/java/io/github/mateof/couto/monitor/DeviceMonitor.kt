package io.github.mateof.couto.monitor

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.R
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.usageFile
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.engine.InventoryReview
import io.github.mateof.couto.engine.ScreenLockReason
import io.github.mateof.couto.engine.Situation
import io.github.mateof.couto.engine.WarningSubject
import io.github.mateof.couto.engine.decide
import io.github.mateof.couto.engine.nextWarnings
import io.github.mateof.couto.lock.CurrentCall
import io.github.mateof.couto.lock.LimitActivity
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.lock.quietForEmergencies
import io.github.mateof.couto.policy.AppliedChange
import io.github.mateof.couto.policy.LockScreenMessage
import io.github.mateof.couto.policy.PolicyApplier
import io.github.mateof.couto.trebello.replyToPanel
import java.time.Duration
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeviceSnapshot(
    val now: ZonedDateTime,
    val decision: Decision,
    val usage: DailyUsage,
    val hasUsageAccess: Boolean,
    val state: LocalState = LocalState(),
    val isScreenLocked: Boolean = false,
)

class DeviceMonitor(private val app: CoutoApp, private val crashGuard: CrashGuard) {
    private val context: Context = app
    private val store = app.store
    private val notices = app.notices
    private val time = app.time
    private val catalog = app.catalog
    private val owner = DeviceOwner(context)
    private val meter = UsageMeter(app.storage.usageFile(), SystemUsageLog(context), SystemDeviceClock(context, time)) { app.trebello.dayEnded(it) }
    private val screenLock = ScreenLock(context)
    private val applier =
        PolicyApplier(app.suspender, screenLock, app.roles, app.suspendedApps, SystemClock::elapsedRealtime) {
            Log.e("CoutoPolicy", "Android rejected a change", it)
        }
    private val lockScreenMessage = LockScreenMessage(context)
    private val currentCall = CurrentCall(context)
    private val lostModeWatch = LostModeWatch(screenLock::show, app.alarm::lostMode) { app.alarm.quietFor(quietForEmergencies) }
    private val warningNotifier = WarningNotifier(context, catalog)
    private val power = context.getSystemService(PowerManager::class.java)
    private val handler = Handler(HandlerThread("couto-monitor").apply { start() }.looper)
    private val current = MutableStateFlow<DeviceSnapshot?>(null)

    val dispatcher: CoroutineDispatcher = handler.asCoroutineDispatcher()

    private val evaluation = Runnable(::evaluate)
    private var areAppsStale = true
    private var issuedWarnings = emptyMap<WarningSubject, Int>()
    private var hadUsageAccess = true
    private var wasClockSuspicious = false
    private var wasStorageFull = false
    private var wasFailing = false
    private var hasFailedStep = false

    val snapshot: StateFlow<DeviceSnapshot?> = current.asStateFlow()

    val hasUsageAccess: Boolean
        get() = meter.hasAccess

    fun evaluateSoon() {
        handler.removeCallbacks(evaluation)
        handler.post(evaluation)
    }

    fun appsChanged() {
        handler.post {
            areAppsStale = true
            applier.forgetApplied()
        }
        evaluateSoon()
    }

    fun screenTurnedOff() {
        handler.post {
            meter.save()
            lostModeWatch.screenTurnedOff()
        }
    }

    fun forget() {
        handler.removeCallbacks(evaluation)
        meter.clear()
        applier.forgetApplied()
        areAppsStale = true
        current.value = null
    }

    private fun evaluate() {
        if (!app.releaseReport.canManage(owner.isActive) || !store.state.value.isSetUp) return
        var delay = MEASURE_EVERY_MILLIS
        try {
            delay = applyRules()
        } finally {
            handler.removeCallbacks(evaluation)
            handler.postDelayed(evaluation, delay)
        }
    }

    private fun applyRules(): Long {
        hasFailedStep = false
        attempt(time::refresh)
        attempt(::refreshApps)
        val state = store.state.value
        val review = state.inventoryOver(catalog.controllable).review(catalog.controllable, state.rules.newAppsOrDefault)
        val measured = measure(state)
        val now = time.now()
        val decision = decide(situation(state, review.inventory, measured, now))
        val canLockScreen = !crashGuard.isLockReleased()
        val change = applier.apply(decision, canLockScreen)
        val isScreenLocked = decision.screenLock != null && canLockScreen && change.isScreenLockApplied
        val replied = reply(state, decision, lockError(decision, canLockScreen, change), now)
        current.value = DeviceSnapshot(now, decision, measured.usage, measured.hasAccess, replied, isScreenLocked)
        attempt { lockScreenMessage.show(state.lostMode) }
        attempt { showLostMode(decision, isScreenLocked) }
        attempt { lostModeWatch.checkEmergencies(isCallVisible(measured.visible, catalog.dialers, catalog.emergencyDialers, isInCall = false)) }
        attempt { showLimit(measured, change, decision) }
        attempt { warn(decision) }
        saveReviewed(review)
        meter.saveIfDue()
        report(decision, change, measured.hasAccess)
        app.storage.saveUnsaved()
        app.lockedBoot.data.saveUnsaved()
        attempt { app.location.refresh(app.trebello.trackingInEffect()) }
        attempt(app.trebello::phoneChanged)
        return delayUntilNext(decision, now)
    }

    private fun lockError(decision: Decision, canLockScreen: Boolean, change: AppliedChange): String? = when {
        decision.screenLock != null && !canLockScreen -> context.getString(R.string.lock_failed_released)
        !change.isScreenLockApplied -> context.getString(R.string.lock_failed_rejected)
        else -> null
    }

    private fun reply(state: LocalState, decision: Decision, lockError: String?, now: ZonedDateTime): LocalState {
        val replied = state.copy(lockReply = state.replyToPanel(decision, lockError, now.toInstant()))
        store.update { if (it.panelOrder == state.panelOrder) it.copy(lockReply = replied.lockReply) else it }
        return replied
    }

    private fun measure(state: LocalState): Measurement {
        var measured = meter.withoutLog()
        attempt { measured = meter.measure(state.rules, state.extraOn(time.now()), catalog.essential, catalog.homes()) }
        return measured
    }

    private fun attempt(step: () -> Unit) {
        try {
            step()
        } catch (error: RuntimeException) {
            hasFailedStep = true
            Log.e("CoutoMonitor", "Android rejected a step", error)
        }
    }

    private fun refreshApps() {
        if (!areAppsStale) return
        catalog.refresh()
        areAppsStale = false
    }

    private fun saveReviewed(review: InventoryReview) {
        store.update { it.copy(inventory = review.inventory) }
        review.newApps.forEach { notices.add(NoticeType.NEW_APP, it) }
    }

    private fun situation(state: LocalState, inventory: AppInventory, measured: Measurement, now: ZonedDateTime) = Situation(
        now = now,
        rules = state.rules,
        usage = measured.usage,
        extra = state.extraOn(now),
        lock = state.lock,
        unlock = state.unlock,
        apps = catalog.controllable,
        essential = catalog.essential,
        unreviewed = inventory.unreviewed,
        visible = measured.visible,
        hasUsageAccess = measured.hasAccess,
        lostMode = state.lostMode,
    )

    private fun showLostMode(decision: Decision, isScreenLocked: Boolean) {
        val lostMode = (decision.screenLock as? ScreenLockReason.ByLostMode)?.lostMode?.takeIf { isScreenLocked }
        lostModeWatch.check(lostMode?.id, power.isInteractive, currentCall.isActive())
    }

    private fun showLimit(measured: Measurement, change: AppliedChange, decision: Decision) {
        if (decision.screenLock != null || !power.isInteractive) return
        val visible = if (measured.hasAccess) measured.visible else measured.visible intersect change.blocked
        val isCallVisible = isCallVisible(measured.visible, catalog.dialers, catalog.emergencyDialers, currentCall.isActive())
        val blocked = visible intersect decision.blockedApps.keys
        val app = appToCover(blocked, LimitActivity.shownApp, isCallVisible) ?: return
        context.startActivity(LimitActivity.intent(context, app))
    }

    private fun warn(decision: Decision) {
        val update = nextWarnings(decision.countdowns, issuedWarnings)
        issuedWarnings = update.issued
        update.due.forEach(warningNotifier::show)
    }

    private fun report(decision: Decision, change: AppliedChange, hasAccess: Boolean) {
        reportOnce(NoticeType.RULE_IGNORED, decision.ignoredRules)
        reportOnce(NoticeType.APP_NOT_BLOCKED, change.rejected)
        reportOnce(NoticeType.ROLE_NOT_CHANGED, change.unchangedRoles)
        val isFailing = hasFailedStep || change.hasFailedStep
        if (isFailing && !wasFailing) notices.add(NoticeType.STEP_FAILED)
        wasFailing = isFailing
        if (hadUsageAccess && !hasAccess) notices.add(NoticeType.USAGE_ACCESS_LOST)
        hadUsageAccess = hasAccess
        if (!wasClockSuspicious && time.isSuspicious) notices.add(NoticeType.CLOCK_CHANGED)
        wasClockSuspicious = time.isSuspicious
        reportStorage()
    }

    private fun reportStorage() {
        val areRulesLost = store.state.value.areRulesLost
        if (areRulesLost && notices.notices.value.none { it.type == NoticeType.RULES_LOST }) notices.add(NoticeType.RULES_LOST)
        val hasNewerData = app.storage.hasNewerData.value
        if (hasNewerData && notices.notices.value.none { it.type == NoticeType.NEWER_DATA }) notices.add(NoticeType.NEWER_DATA)
        app.storage.takeDamagedFiles().forEach {
            notices.add(if (it.wasRecovered) NoticeType.DATA_RECOVERED else NoticeType.DATA_LOST)
        }
        val isStorageFull = app.storage.hasUnsavedChanges.value
        if (!wasStorageFull && isStorageFull) notices.add(NoticeType.STORAGE_FULL)
        wasStorageFull = isStorageFull
    }

    private fun reportOnce(type: NoticeType, apps: Set<String>) {
        val reported = notices.notices.value.filter { it.type == type }.map { it.app }
        (apps - reported.toSet()).forEach { notices.add(type, it) }
    }

    private fun delayUntilNext(decision: Decision, now: ZonedDateTime): Long {
        val untilChange = Duration.between(now.toInstant(), decision.nextChange).toMillis()
        val longest = if (power.isInteractive) MEASURE_EVERY_MILLIS else SLEEPING_MILLIS
        return untilChange.coerceIn(SHORTEST_DELAY_MILLIS, longest)
    }

    private companion object {
        const val SHORTEST_DELAY_MILLIS = 50L
        const val MEASURE_EVERY_MILLIS = 5_000L
        const val SLEEPING_MILLIS = 60_000L
    }
}
