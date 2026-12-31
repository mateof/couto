package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.Tracking
import io.github.mateof.couto.engine.usualTrackInterval
import io.github.mateof.couto.engine.with
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

private val askedLocationIsShown = Duration.ofHours(12)

data class PanelOrder(val id: String, val isActive: Boolean, val until: Instant?, val askedAt: Instant?)

enum class ReplyState(val key: String) {
    RECEIVED("recibido"),
    APPLIED("aplicado"),
    FAILED("fallido"),
    OPENED("abierto_pin"),
    ENDED("terminado"),
}

data class LockReply(val orderId: String, val state: ReplyState, val at: Instant, val error: String? = null)

enum class RequestStatus { PENDING, APPROVED, REJECTED, NOT_ACCEPTED }

data class TimeRequest(
    val askedAt: Instant,
    val app: String?,
    val minutes: Int,
    val status: RequestStatus = RequestStatus.PENDING,
    val grantedMinutes: Int? = null,
    val answeredAt: Instant? = null,
)

data class LocalState(
    val isSetUp: Boolean = false,
    val rules: RuleSet = RuleSet(),
    val lock: LockOrder? = null,
    val lockedHereAt: Instant? = null,
    val panelOrder: PanelOrder? = null,
    val lockReply: LockReply? = null,
    val ruleVersions: Map<String, Long> = emptyMap(),
    val requests: List<TimeRequest> = emptyList(),
    val unlock: AdminUnlock = AdminUnlock(),
    val extra: ExtraTime? = null,
    val grants: List<TimeGrant> = emptyList(),
    val inventory: AppInventory = AppInventory(),
    val areRulesLost: Boolean = false,
    val tracking: Tracking? = null,
    val locatedAt: Instant? = null,
    val locatedSeenAt: Instant? = null,
    val isLocationBorrowed: Boolean = false,
    val lostMode: LostMode? = null,
    val openedLostModes: Set<String> = emptySet(),
    val alarmVolumeBefore: Int? = null,
) {
    val trackingInForce: Tracking?
        get() = if (lostMode == null) {
            tracking
        } else {
            Tracking(tracking?.id ?: lostMode.id, minOf(tracking?.every ?: usualTrackInterval, usualTrackInterval))
        }

    fun openingLostMode(id: String): LocalState =
        copy(lostMode = lostMode?.takeUnless { it.id == id }, openedLostModes = openedLostModes + id)

    fun inventoryOver(installed: Set<String>): AppInventory =
        if (areRulesLost && inventory == AppInventory()) AppInventory(known = installed) else inventory

    fun askedLocationToShow(now: Instant): Instant? = locatedAt?.takeIf { locatedSeenAt == null || locatedSeenAt.isAfter(now - askedLocationIsShown) }

    fun extraOn(now: ZonedDateTime): ExtraTime? = extra.with(grants, now)
}
