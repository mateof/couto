package io.github.mateof.couto.monitor

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.usageFile
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.engine.InventoryReview
import io.github.mateof.couto.engine.Situation
import io.github.mateof.couto.engine.WarningSubject
import io.github.mateof.couto.engine.decide
import io.github.mateof.couto.engine.nextWarnings
import io.github.mateof.couto.lock.LimitActivity
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.policy.PolicyApplier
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
)

class DeviceMonitor(private val app: CoutoApp, private val crashGuard: CrashGuard) {
    private val context: Context = app
    private val store = app.store
    private val notices = app.notices
    private val time = app.time
    private val catalog = app.catalog
    private val owner = DeviceOwner(context)
    private val meter = UsageMeter(app.storage.usageFile(), SystemUsageLog(context), SystemDeviceClock(context, time))
    private val applier =
        PolicyApplier(app.suspender, ScreenLock(context), app.roles, app.suspendedApps, SystemClock::elapsedRealtime)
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

    fun save() {
        handler.post(meter::save)
    }

    fun forget() {
        handler.removeCallbacks(evaluation)
        meter.clear()
        applier.forgetApplied()
        areAppsStale = true
        current.value = null
    }

    private fun evaluate() {
        if (!owner.isActive || !store.state.value.isSetUp) return
        time.refresh()
        refreshApps()
        val state = store.state.value
        val review = state.inventoryOver(catalog.controllable).review(catalog.controllable, state.rules.newAppsOrDefault)
        val measured = meter.measure(state.rules, state.extra, catalog.essential, catalog.launchers)
        val now = time.now()
        val decision = decide(situation(state, review.inventory, measured, now))
        val change = applier.apply(decision, canLockScreen = !crashGuard.isLockReleased())
        current.value = DeviceSnapshot(now, decision, measured.usage, measured.hasAccess)
        showLimit(if (measured.hasAccess) measured.visible else measured.visible intersect change.blocked, decision)
        warn(decision)
        saveReviewed(review)
        meter.saveIfDue()
        report(decision, change.rejected, measured.hasAccess)
        app.storage.saveUnsaved()
        handler.removeCallbacks(evaluation)
        handler.postDelayed(evaluation, delayUntilNext(decision, now))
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
        extra = state.extra,
        lock = state.lock,
        unlock = state.unlock,
        apps = catalog.controllable,
        essential = catalog.essential,
        unreviewed = inventory.unreviewed,
        visible = measured.visible,
        hasUsageAccess = measured.hasAccess,
    )

    private fun showLimit(visible: Set<String>, decision: Decision) {
        if (decision.screenLock != null || !power.isInteractive) return
        val blocked = visible.filter { it in decision.blockedApps }
        if (blocked.isEmpty() || LimitActivity.isShowingAny(blocked)) return
        context.startActivity(LimitActivity.intent(context, blocked.first()))
    }

    private fun warn(decision: Decision) {
        val update = nextWarnings(decision.countdowns, issuedWarnings)
        issuedWarnings = update.issued
        update.due.forEach(warningNotifier::show)
    }

    private fun report(decision: Decision, rejected: Set<String>, hasAccess: Boolean) {
        reportOnce(NoticeType.RULE_IGNORED, decision.ignoredRules)
        reportOnce(NoticeType.APP_NOT_BLOCKED, rejected)
        if (hadUsageAccess && !hasAccess) notices.add(NoticeType.USAGE_ACCESS_LOST)
        hadUsageAccess = hasAccess
        if (!wasClockSuspicious && time.isSuspicious) notices.add(NoticeType.CLOCK_CHANGED)
        wasClockSuspicious = time.isSuspicious
        reportStorage()
    }

    private fun reportStorage() {
        val areRulesLost = store.state.value.areRulesLost
        if (areRulesLost && notices.notices.value.none { it.type == NoticeType.RULES_LOST }) notices.add(NoticeType.RULES_LOST)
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
