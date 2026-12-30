package io.github.mateof.couto.data

import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.VisibleActivity
import io.github.mateof.couto.engine.VisibleApps
import java.time.Duration
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

data class UsageRecord(
    val usage: DailyUsage,
    val visible: VisibleApps,
    val isScreenOn: Boolean,
    val measuredUntilMillis: Long,
    val lastEventMillis: Long,
    val bootCount: Int,
)

fun Storage.usageFile(): StoredFile<UsageRecord> = overwrittenFile(
    name = "usage.json",
    format = Format(UsageRecord::toJson, JSONObject::toUsageRecord),
    slotBytes = 64 * 1024,
)

private fun UsageRecord.toJson() = JSONObject()
    .put("day", usage.day.toString())
    .put("total", usage.total.toMillis())
    .put("apps", usage.apps.toJsonMillis())
    .put("totalExtra", usage.totalExtra.toMillis())
    .put("appExtra", usage.appExtra.toJsonMillis())
    .put("resumed", visible.resumed.toJson())
    .put("paused", visible.paused.toJson())
    .put("isScreenOn", isScreenOn)
    .put("measuredUntil", measuredUntilMillis)
    .put("lastEvent", lastEventMillis)
    .put("bootCount", bootCount)

private fun JSONObject.toUsageRecord() = UsageRecord(
    usage = DailyUsage(
        day = LocalDate.parse(getString("day")),
        total = getOr("total", Duration.ZERO, JSONObject::duration),
        apps = map("apps", JSONObject::duration),
        totalExtra = getOr("totalExtra", Duration.ZERO, JSONObject::duration),
        appExtra = map("appExtra", JSONObject::duration),
    ),
    visible = VisibleApps(activities("resumed"), activities("paused")),
    isScreenOn = getOr("isScreenOn", true, JSONObject::getBoolean),
    measuredUntilMillis = getLong("measuredUntil"),
    lastEventMillis = getLong("lastEvent"),
    bootCount = getInt("bootCount"),
)

private fun Set<VisibleActivity>.toJson() =
    JSONArray(map { JSONObject().put("app", it.app).put("name", it.name) })

private fun JSONObject.activities(key: String): Set<VisibleActivity> =
    objects(key).map { VisibleActivity(it.getString("app"), it.getString("name")) }.toSet()
