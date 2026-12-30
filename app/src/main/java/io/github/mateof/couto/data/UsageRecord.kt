package io.github.mateof.couto.data

import android.content.Context
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.VisibleActivity
import io.github.mateof.couto.engine.VisibleApps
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

class UsageStore(context: Context) {
    private val file = JsonFile(context, "usage.json")

    fun read(): UsageRecord? = file.read()?.toUsageRecord()

    fun write(record: UsageRecord) = file.write(record.toJson())

    fun clear() = file.delete()
}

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
        total = duration("total"),
        apps = map("apps", JSONObject::duration),
        totalExtra = duration("totalExtra"),
        appExtra = map("appExtra", JSONObject::duration),
    ),
    visible = VisibleApps(activities("resumed"), activities("paused")),
    isScreenOn = getBoolean("isScreenOn"),
    measuredUntilMillis = getLong("measuredUntil"),
    lastEventMillis = getLong("lastEvent"),
    bootCount = getInt("bootCount"),
)

private fun Set<VisibleActivity>.toJson() =
    JSONArray(map { JSONObject().put("app", it.app).put("name", it.name) })

private fun JSONObject.activities(key: String): Set<VisibleActivity> =
    objects(key).map { VisibleActivity(it.getString("app"), it.getString("name")) }.toSet()
