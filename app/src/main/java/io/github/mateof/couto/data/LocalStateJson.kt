package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LiftedLimits
import io.github.mateof.couto.engine.LiftedWindow
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.NewApps
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.Tracking
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONArray
import org.json.JSONObject

fun LocalState.toJson() = JSONObject()
    .put("isSetUp", isSetUp)
    .put("rules", rules.toJson())
    .put("lock", lock?.toJson())
    .put("lockedHereAt", lockedHereAt?.toEpochMilli())
    .put("panelOrder", panelOrder?.toJson())
    .put("lockReply", lockReply?.toJson())
    .put("ruleVersions", JSONObject(ruleVersions))
    .put("requests", JSONArray(requests.map { it.toJson() }))
    .put("unlock", unlock.toJson())
    .put("extra", extra?.toJson())
    .put("grants", JSONArray(grants.map { it.toJson() }))
    .put("knownApps", inventory.known.toJsonStrings())
    .put("unreviewedApps", inventory.unreviewed.toJsonStrings())
    .put("areRulesLost", areRulesLost)
    .put("tracking", tracking?.toJson())
    .put("locatedAt", locatedAt?.toEpochMilli())
    .put("locatedSeenAt", locatedSeenAt?.toEpochMilli())
    .put("isLocationBorrowed", isLocationBorrowed)
    .put("lostMode", lostMode?.toJson())
    .put("openedLostModes", openedLostModes.toJsonStrings())
    .put("alarmVolumeBefore", alarmVolumeBefore)

fun JSONObject.toLocalState() = LocalState(
    isSetUp = getBoolean("isSetUp"),
    rules = getJSONObject("rules").toRuleSet(),
    lock = getOrNull("lock", JSONObject::getJSONObject)?.toLockOrder(),
    lockedHereAt = getOrNull("lockedHereAt", JSONObject::instant),
    panelOrder = getOrNull("panelOrder", JSONObject::getJSONObject)?.toPanelOrder(),
    lockReply = getOrNull("lockReply", JSONObject::getJSONObject)?.toLockReply(),
    ruleVersions = map("ruleVersions", JSONObject::getLong),
    requests = objects("requests").map { it.toTimeRequest() },
    unlock = getOrNull("unlock", JSONObject::getJSONObject)?.toAdminUnlock() ?: AdminUnlock(),
    extra = getOrNull("extra", JSONObject::getJSONObject)?.toExtraTime(),
    grants = objects("grants").map { it.toTimeGrant() },
    inventory = AppInventory(strings("knownApps"), strings("unreviewedApps")),
    areRulesLost = getOr("areRulesLost", false, JSONObject::getBoolean),
    tracking = getOrNull("tracking", JSONObject::getJSONObject)?.toTracking(),
    locatedAt = getOrNull("locatedAt", JSONObject::instant),
    locatedSeenAt = getOrNull("locatedSeenAt", JSONObject::instant),
    isLocationBorrowed = getOr("isLocationBorrowed", false, JSONObject::getBoolean),
    lostMode = getOrNull("lostMode", JSONObject::getJSONObject)?.toLostMode(),
    openedLostModes = strings("openedLostModes"),
    alarmVolumeBefore = getOrNull("alarmVolumeBefore", JSONObject::getInt),
)

private fun RuleSet.toJson() = JSONObject()
    .put("apps", JSONObject(apps.mapValues { it.value.name }))
    .put("appLimits", JSONObject(appLimits.mapValues { it.value.toJson() }))
    .put("totalLimit", totalLimit?.toJson())
    .put("schedules", JSONArray(schedules.map { it.toJson() }))
    .put("newApps", newApps?.name)

private fun JSONObject.toRuleSet() = RuleSet(
    apps = map("apps") { AppAccess.valueOf(getString(it)) },
    appLimits = map("appLimits") { getJSONObject(it).toDailyLimit() },
    totalLimit = getOrNull("totalLimit", JSONObject::getJSONObject)?.toDailyLimit(),
    schedules = objects("schedules").map { it.toSchedule() },
    newApps = getOrNull("newApps", JSONObject::getString)?.let(NewApps::valueOf),
)

private fun DailyLimit.toJson() = JSONObject()
    .put("weekday", weekdayMinutes)
    .put("weekend", weekendMinutes)

private fun JSONObject.toDailyLimit() =
    DailyLimit(getOrNull("weekday", JSONObject::getInt), getOrNull("weekend", JSONObject::getInt))

private fun Schedule.toJson() = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("kind", kind.name)
    .put("days", days.map { it.name }.toJsonStrings())
    .put("start", start.toString())
    .put("end", end.toString())
    .put("allowedApps", allowedApps.toJsonStrings())

private fun JSONObject.toSchedule() = Schedule(
    id = getString("id"),
    name = getOr("name", "", JSONObject::getString),
    kind = getOrNull("kind", JSONObject::getString)?.let(ScheduleKind::valueOf) ?: ScheduleKind.DOWNTIME,
    days = strings("days").map(DayOfWeek::valueOf).toSet(),
    start = LocalTime.parse(getString("start")),
    end = LocalTime.parse(getString("end")),
    allowedApps = strings("allowedApps"),
)

private fun Tracking.toJson() = JSONObject().put("id", id).put("every", every.toMillis())

private fun JSONObject.toTracking() = Tracking(getString("id"), duration("every"))

private fun LockOrder.toJson() = JSONObject().put("id", id).put("until", until?.toEpochMilli())

private fun JSONObject.toLockOrder() =
    LockOrder(getString("id"), getOrNull("until", JSONObject::instant))

private fun LostMode.toJson() = JSONObject().put("id", id).put("message", message).put("phone", phone)

private fun JSONObject.toLostMode() =
    LostMode(getString("id"), getOrNull("message", JSONObject::getString), getOrNull("phone", JSONObject::getString))

private fun PanelOrder.toJson() = JSONObject()
    .put("id", id)
    .put("isActive", isActive)
    .put("until", until?.toEpochMilli())
    .put("askedAt", askedAt?.toEpochMilli())

private fun JSONObject.toPanelOrder() = PanelOrder(
    id = getString("id"),
    isActive = getBoolean("isActive"),
    until = getOrNull("until", JSONObject::instant),
    askedAt = getOrNull("askedAt", JSONObject::instant),
)

private fun LockReply.toJson() = JSONObject()
    .put("orderId", orderId)
    .put("state", state.name)
    .put("at", at.toEpochMilli())
    .put("error", error)

private fun JSONObject.toLockReply() = LockReply(
    orderId = getString("orderId"),
    state = ReplyState.valueOf(getString("state")),
    at = instant("at"),
    error = getOrNull("error", JSONObject::getString),
)

private fun TimeRequest.toJson() = JSONObject()
    .put("askedAt", askedAt.toEpochMilli())
    .put("app", app)
    .put("minutes", minutes)
    .put("status", status.name)
    .put("grantedMinutes", grantedMinutes)
    .put("answeredAt", answeredAt?.toEpochMilli())

private fun JSONObject.toTimeRequest() = TimeRequest(
    askedAt = instant("askedAt"),
    app = getOrNull("app", JSONObject::getString),
    minutes = getInt("minutes"),
    status = RequestStatus.valueOf(getString("status")),
    grantedMinutes = getOrNull("grantedMinutes", JSONObject::getInt),
    answeredAt = getOrNull("answeredAt", JSONObject::instant),
)

private fun AdminUnlock.toJson() = JSONObject()
    .put("pausedUntil", pausedUntil?.toEpochMilli())
    .put("pausedLockId", pausedLockId)
    .put("areRulesPaused", areRulesPaused)
    .put("liftedLocks", liftedLocks.toJsonStrings())
    .put("liftedWindows", JSONArray(liftedWindows.map { it.toJson() }))
    .put("liftedLimits", liftedLimits?.toJson())

private fun JSONObject.toAdminUnlock() = AdminUnlock(
    pausedUntil = getOrNull("pausedUntil", JSONObject::instant),
    pausedLockId = getOrNull("pausedLockId", JSONObject::getString),
    areRulesPaused = getOr("areRulesPaused", false, JSONObject::getBoolean),
    liftedLocks = strings("liftedLocks"),
    liftedWindows = objects("liftedWindows").map { it.toLiftedWindow() }.toSet(),
    liftedLimits = getOrNull("liftedLimits", JSONObject::getJSONObject)?.toLiftedLimits(),
)

private fun LiftedWindow.toJson() = JSONObject().put("scheduleId", scheduleId).put("end", end.toEpochMilli())

private fun JSONObject.toLiftedWindow() = LiftedWindow(getString("scheduleId"), instant("end"))

private fun LiftedLimits.toJson() = JSONObject()
    .put("day", day.toString())
    .put("total", total?.toMillis())
    .put("apps", apps.toJsonMillis())

private fun JSONObject.toLiftedLimits() = LiftedLimits(
    day = LocalDate.parse(getString("day")),
    total = getOrNull("total", JSONObject::duration),
    apps = map("apps", JSONObject::duration),
)

private fun ExtraTime.toJson() = JSONObject()
    .put("day", day.toString())
    .put("total", total.toMillis())
    .put("apps", apps.toJsonMillis())

private fun JSONObject.toExtraTime() = ExtraTime(
    day = LocalDate.parse(getString("day")),
    total = getOr("total", Duration.ZERO, JSONObject::duration),
    apps = map("apps", JSONObject::duration),
)

private fun TimeGrant.toJson() = JSONObject()
    .put("requestId", requestId)
    .put("at", at.toEpochMilli())
    .put("app", app)
    .put("amount", amount.toMillis())

private fun JSONObject.toTimeGrant() = TimeGrant(
    requestId = getString("requestId"),
    at = instant("at"),
    app = getOrNull("app", JSONObject::getString),
    amount = duration("amount"),
)
