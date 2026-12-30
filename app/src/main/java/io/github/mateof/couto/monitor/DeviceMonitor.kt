package io.github.mateof.couto.monitor

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.apps.AppCatalog
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.NoticeLog
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.engine.Situation
import io.github.mateof.couto.engine.WarningSubject
import io.github.mateof.couto.engine.decide
import io.github.mateof.couto.engine.nextWarnings
import io.github.mateof.couto.lock.LimitActivity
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

class DeviceMonitor(
    private val context: Context,
    private val store: StateStore,
    private val notices: NoticeLog,
    private val time: TimeSource,
    private val catalog: AppCatalog,
    private val crashGuard: CrashGuard,
) {
    private val owner = DeviceOwner(context)
    private val meter = UsageMeter(context, time)
    private val applier = PolicyApplier(context)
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
        reviewInventory()
        val state = store.state.value
        val record = meter.measure(state.rules, state.extra, catalog.essential, catalog.launchers)
        val now = time.now()
        val decision = decide(situation(state, record.usage, record.visible.packages, now))
        val change = applier.apply(decision, catalog.controllable, canLockScreen = !crashGuard.isLockReleased())
        current.value = DeviceSnapshot(now, decision, record.usage, meter.hasAccess)
        showLimit(change.blocked intersect record.visible.packages, decision)
        warn(decision)
        report(decision, change.rejected)
        handler.removeCallbacks(evaluation)
        handler.postDelayed(evaluation, delayUntilNext(decision, now))
    }

    private fun refreshApps() {
        if (!areAppsStale) return
        catalog.refresh()
        areAppsStale = false
    }

    private fun reviewInventory() {
        val state = store.state.value
        val review = state.inventory.review(catalog.controllable, state.rules.newAppsOrDefault)
        store.update { it.copy(inventory = review.inventory) }
        review.newApps.forEach { notices.add(NoticeType.NEW_APP, it) }
    }

    private fun situation(state: LocalState, usage: DailyUsage, visible: Set<String>, now: ZonedDateTime) = Situation(
        now = now,
        rules = state.rules,
        usage = usage,
        extra = state.extra,
        lock = state.lock,
        unlock = state.unlock,
        apps = catalog.controllable,
        essential = catalog.essential,
        unreviewed = state.inventory.unreviewed,
        visible = visible,
    )

    private fun showLimit(closedApps: Set<String>, decision: Decision) {
        if (decision.screenLock != null) return
        closedApps
            .firstOrNull { decision.blockedApps[it] in limitReasons }
            ?.let { context.startActivity(LimitActivity.intent(context, it)) }
    }

    private fun warn(decision: Decision) {
        val update = nextWarnings(decision.countdowns, issuedWarnings)
        issuedWarnings = update.issued
        update.due.forEach(warningNotifier::show)
    }

    private fun report(decision: Decision, rejected: Set<String>) {
        reportOnce(NoticeType.RULE_IGNORED, decision.ignoredRules)
        reportOnce(NoticeType.APP_NOT_BLOCKED, rejected)
        if (hadUsageAccess && !meter.hasAccess) notices.add(NoticeType.USAGE_ACCESS_LOST)
        hadUsageAccess = meter.hasAccess
        if (!wasClockSuspicious && time.isSuspicious) notices.add(NoticeType.CLOCK_CHANGED)
        wasClockSuspicious = time.isSuspicious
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
        val limitReasons = setOf(BlockReason.APP_LIMIT, BlockReason.TOTAL_LIMIT)
    }
}
