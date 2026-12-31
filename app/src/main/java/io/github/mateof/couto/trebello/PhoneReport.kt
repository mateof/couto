package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.data.LockReply
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.key
import io.github.mateof.couto.data.minutes
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.ScreenLockReason
import io.github.mateof.couto.monitor.DeviceSnapshot
import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

private const val LONGEST_NAME = 120
private const val LONGEST_INVENTORY_BYTES = 60 * 1024
private val reasonsInPanel = LiftedReason.entries.toSet() - LiftedReason.USAGE_ACCESS
private val noticesInPanel = setOf(
    NoticeType.PIN_FAILURES,
    NoticeType.NEW_APP,
    NoticeType.APP_NOT_BLOCKED,
    NoticeType.RULE_IGNORED,
    NoticeType.OPENED_WITH_PIN,
    NoticeType.OPENED_WITH_CODE,
    NoticeType.USAGE_ACCESS_LOST,
    NoticeType.CLOCK_CHANGED,
    NoticeType.REPEATED_FAILURES,
    NoticeType.RECOVERY_USED,
)

data class PhoneFacts(
    val appVersion: String,
    val android: String,
    val model: String,
    val battery: Int?,
    val isCharging: Boolean,
    val network: String,
    val permissions: Map<String, String>,
    val problems: List<String>,
    val tracking: String? = null,
)

class PhoneReport(private val changing: JSONObject, private val steady: JSONObject, val usage: DailyUsage) {
    val standing: String = steady.toString()

    fun status(now: Instant): JSONObject {
        val status = JSONObject().put("vistoEn", now.toEpochMilli())
        listOf(steady, changing).forEach { part -> part.keys().forEach { status.put(it, part.get(it)) } }
        val time = JSONObject(steady.getJSONObject("tiempo").toString()).put("usado", usage.total.seconds)
        return status.put("tiempo", time)
    }
}

fun reportOf(snapshot: DeviceSnapshot, lastOpening: Notice?, facts: PhoneFacts): PhoneReport = PhoneReport(
    changing = JSONObject()
        .put("bateria", facts.battery ?: JSONObject.NULL)
        .put("cargando", facts.isCharging)
        .put("red", facts.network),
    steady = JSONObject()
        .put("versionApp", facts.appVersion)
        .put("android", facts.android)
        .put("modelo", facts.model)
        .put("zonaHoraria", snapshot.now.zone.id)
        .put("permisos", JSONObject(facts.permissions))
        .put("bloqueo", snapshot.state.lockReply?.toJson() ?: JSONObject.NULL)
        .put("pantalla", screen(snapshot))
        .put("tiempo", dailyTime(snapshot))
        .put("desbloqueo", openingInEffect(snapshot, lastOpening) ?: JSONObject.NULL)
        .put("aplicado", applied(snapshot).put("seguimiento", facts.tracking))
        .put("errores", JSONArray(facts.problems.map { JSONObject().put("texto", it) })),
    usage = snapshot.usage,
)

fun usageData(usage: DailyUsage): JSONObject = JSONObject()
    .put("dia", usage.day.toString())
    .put("segundos", JSONObject(usage.apps.mapValues { it.value.seconds }.filterValues { it > 0 }))
    .put("total", usage.total.seconds)
    .put("extra", usage.totalExtra.seconds)

fun inventoryData(apps: List<InstalledApp>): JSONArray {
    var bytes = 0
    val fitting = apps.sortedWith(compareBy({ it.isSystem }, { it.app })).map { it.toJson() }.takeWhile {
        bytes += it.toString().encodeToByteArray().size + 1
        bytes <= LONGEST_INVENTORY_BYTES
    }
    return JSONArray(fitting)
}

fun noticeData(notice: Notice, appName: (String) -> String): JSONObject? {
    if (notice.type !in noticesInPanel) return null
    return JSONObject()
        .put("tipo", notice.type.key)
        .put("ocurridoEn", notice.createdAt.toEpochMilli())
        .put("paquete", notice.app)
        .put("nombre", notice.app?.let(appName)?.take(LONGEST_NAME))
        .put("motivo", notice.opening?.reason?.takeIf { it in reasonsInPanel }?.key)
        .put("duracion", notice.opening?.choice?.key)
        .put("minutos", notice.opening?.choice?.minutes)
}

fun requestData(app: String?, name: String?, minutes: Int, askedAt: Instant): JSONObject = JSONObject()
    .put("paquete", app)
    .put("nombre", name?.take(LONGEST_NAME))
    .put("minutos", minutes)
    .put("pedidaEn", askedAt.toEpochMilli())

private fun InstalledApp.toJson() = JSONObject()
    .put("paquete", app)
    .put("nombre", name.take(LONGEST_NAME))
    .put("sistema", isSystem)
    .put("esencial", isEssential)
    .put("pendiente", isUnreviewed)
    .put("instaladaEn", installedAtMillis)

private fun LockReply.toJson() = JSONObject()
    .put("id", orderId)
    .put("estado", state.key)
    .put("en", at.toEpochMilli())
    .put("error", error)

private fun screen(snapshot: DeviceSnapshot): JSONObject {
    val decision = snapshot.decision
    val reason = decision.screenLock.takeIf { snapshot.isScreenLocked }
    return when {
        reason is ScreenLockReason.ByLostMode -> screen("perdido", null).put("id", reason.lostMode.id)
        reason is ScreenLockReason.ByOrder -> screen("orden", reason.order.until)
        reason is ScreenLockReason.BySchedule -> {
            val mode = if (reason.window.schedule.kind == ScheduleKind.SCHOOL) "escuela" else "descanso"
            screen(mode, reason.window.end.toInstant()).put("nombre", reason.window.schedule.name)
        }
        BlockReason.TOTAL_LIMIT in decision.blockedApps.values ->
            screen("limite_total", snapshot.usage.day.plusDays(1).atStartOfDay(snapshot.now.zone).toInstant())
        else -> screen("libre", null)
    }
}

private fun screen(mode: String, until: Instant?) = JSONObject().put("modo", mode).put("hasta", until?.toEpochMilli())

private fun dailyTime(snapshot: DeviceSnapshot): JSONObject {
    val extra = snapshot.state.extraOn(snapshot.now)?.takeIf { it.day == snapshot.usage.day }
    return JSONObject()
        .put("dia", snapshot.usage.day.toString())
        .put("limite", snapshot.state.rules.totalLimit?.on(snapshot.usage.day)?.seconds)
        .put("extra", (extra?.total ?: Duration.ZERO).seconds)
}

private fun openingInEffect(snapshot: DeviceSnapshot, lastOpening: Notice?): JSONObject? {
    val opening = lastOpening?.opening ?: return null
    val state = snapshot.state
    if (!state.unlock.isInEffect(state.lock, snapshot.now)) return null
    return JSONObject()
        .put("en", lastOpening.createdAt.toEpochMilli())
        .put("motivo", opening.reason?.takeIf { it in reasonsInPanel }?.key)
        .put("duracion", opening.choice.key)
        .put("minutos", opening.choice.minutes)
        .put("hasta", state.unlock.pausedUntil?.toEpochMilli())
        .put("con", "codigo".takeIf { lastOpening.type == NoticeType.OPENED_WITH_CODE })
}

private fun applied(snapshot: DeviceSnapshot) = JSONObject()
    .put("reglas", JSONObject(snapshot.state.ruleVersions))
    .put("solicitudes", JSONArray(snapshot.state.grants.map { it.requestId }))
