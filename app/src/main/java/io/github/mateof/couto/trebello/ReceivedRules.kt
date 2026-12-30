package io.github.mateof.couto.trebello

import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.NewApps
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.mergeRules
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeParseException
import org.json.JSONObject

private val minutesInADay = 0L..1440L
private val weekdays = 1L..7L
private val accesses = mapOf("siempre" to AppAccess.ALWAYS, "permitida" to AppAccess.ALLOWED, "bloqueada" to AppAccess.BLOCKED)
private val scheduleKinds = mapOf("descanso" to ScheduleKind.DOWNTIME, "escuela" to ScheduleKind.SCHOOL)
private val newAppPolicies = mapOf("bloquear" to NewApps.BLOCK, "permitir" to NewApps.ALLOW)

private typealias RuleChange = (RuleSet) -> RuleSet

class ReceivedRule(val id: String, val version: Long, val updatedAt: Long, val isOfDevice: Boolean, val addTo: (RuleSet) -> RuleSet)

fun combineRules(received: List<ReceivedRule>): RuleSet {
    val (ofDevice, ofChild) = received.sortedWith(compareBy({ it.updatedAt }, { it.id })).partition { it.isOfDevice }
    val merged = mergeRules(child = ofChild.combined(), device = ofDevice.combined())
    return merged.copy(
        appLimits = merged.appLimits.filterValues { it != noLimit },
        totalLimit = merged.totalLimit?.takeIf { it != noLimit },
    )
}

private val noLimit = DailyLimit(null, null)

private fun List<ReceivedRule>.combined() = fold(RuleSet()) { rules, received -> received.addTo(rules) }

fun JSONObject.toReceivedRule(deviceId: String): ReceivedRule? {
    val data = section("data")
    if (data.opt("activa") == false) return null
    val id = text("id")
    val addTo = when (data.text("tipo")) {
        "app" -> data.toAppAccess()
        "limite" -> data.toAppLimit()
        "total" -> data.toTotalLimit()
        "horario" -> data.toSchedule(id)
        "nuevas" -> data.toNewApps()
        "web" -> return null
        else -> throw Misunderstood("tipo")
    }
    val updatedAt = wholeOrNull("updatedAt") ?: throw Misunderstood("updatedAt")
    val version = wholeOrNull("version") ?: throw Misunderstood("version")
    return ReceivedRule(id, version, updatedAt, isOfDevice = data.textOrNull("dispositivo") == deviceId, addTo)
}

private fun JSONObject.toAppAccess(): RuleChange {
    val app = text("paquete")
    val access = choice("acceso", accesses)
    return { it.copy(apps = it.apps + (app to access)) }
}

private fun JSONObject.toAppLimit(): RuleChange {
    val app = text("paquete")
    val limit = toDailyLimit()
    return { it.copy(appLimits = it.appLimits + (app to limit)) }
}

private fun JSONObject.toTotalLimit(): RuleChange {
    val limit = toDailyLimit()
    return { it.copy(totalLimit = limit) }
}

private fun JSONObject.toNewApps(): RuleChange {
    val policy = choice("nuevas", newAppPolicies)
    return { it.copy(newApps = policy) }
}

private fun JSONObject.toSchedule(id: String): RuleChange {
    val schedule = Schedule(
        id = id,
        name = textOrNull("nombre").orEmpty(),
        kind = choice("clase", scheduleKinds),
        days = list("dias").map { DayOfWeek.of(asWhole("dias", it, weekdays).toInt()) }.toSet(),
        start = time("empieza"),
        end = time("termina"),
        allowedApps = if (isNull("permitidas")) emptySet() else apps("permitidas"),
    )
    if (schedule.days.isEmpty()) throw Misunderstood("dias")
    return { it.copy(schedules = it.schedules + schedule) }
}

private fun JSONObject.toDailyLimit() = DailyLimit(
    weekdayMinutes = wholeOrNull("laborable", minutesInADay)?.toInt(),
    weekendMinutes = wholeOrNull("finde", minutesInADay)?.toInt(),
)

private fun JSONObject.apps(key: String): Set<String> = list(key).map { it as? String ?: throw Misunderstood(key) }.toSet()

private fun JSONObject.time(key: String): LocalTime = try {
    LocalTime.parse(text(key))
} catch (_: DateTimeParseException) {
    throw Misunderstood(key)
}
