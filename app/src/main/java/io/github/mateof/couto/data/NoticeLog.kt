package io.github.mateof.couto.data

import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.UnlockChoice
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

private const val USUAL_QUOTA = 20
private const val IMPORTANT_QUOTA = 100

enum class NoticeType(val key: String, val quota: Int = USUAL_QUOTA) {
    PIN_FAILURES("pin_fallos", IMPORTANT_QUOTA),
    NEW_APP("app_nueva"),
    APP_NOT_BLOCKED("app_no_bloqueada"),
    RULE_IGNORED("regla_ignorada"),
    OPENED_WITH_PIN("abierto_pin", IMPORTANT_QUOTA),
    OPENED_WITH_CODE("abierto_codigo", IMPORTANT_QUOTA),
    USAGE_ACCESS_LOST("permiso_uso"),
    CLOCK_CHANGED("hora_cambiada"),
    REPEATED_FAILURES("fallos_app"),
    RECOVERY_USED("codigo_usado"),
    STORAGE_FULL("sin_espacio"),
    DATA_RECOVERED("datos_recuperados"),
    DATA_LOST("datos_perdidos"),
    RULES_LOST("reglas_perdidas"),
    ROLE_NOT_CHANGED("funcion_no_cambiada"),
    STEP_FAILED("paso_fallido"),
    RELEASE_INTERRUPTED("liberacion_cortada"),
    NEWER_DATA("datos_mas_nuevos"),
}

data class Opening(val reason: LiftedReason?, val choice: UnlockChoice)

data class Notice(
    val id: String,
    val type: NoticeType,
    val createdAt: Instant,
    val app: String? = null,
    val opening: Opening? = null,
)

fun List<Notice>.lastUnlock(): Notice? = lastOrNull { it.opening != null && it.opening.reason != LiftedReason.LOST_MODE }

class NoticeLog(storage: Storage, private val onAdded: (Notice) -> Unit = {}, private val now: () -> Instant) {
    private val file = storage.overwrittenFile(
        name = "notices.json",
        format = Format(List<Notice>::toJson, JSONObject::toNotices, migrations = listOf(::withoutCodes, ::withoutLostMode)),
        slotBytes = 128 * 1024,
    )
    private val current = MutableStateFlow(file.read().valueOrNull().orEmpty())

    val notices: StateFlow<List<Notice>> = current.asStateFlow()

    fun add(type: NoticeType, app: String? = null) = add(Notice(UUID.randomUUID().toString(), type, now(), app))

    fun addOpening(opening: Opening, isWithCode: Boolean) {
        val type = if (isWithCode) NoticeType.OPENED_WITH_CODE else NoticeType.OPENED_WITH_PIN
        add(Notice(UUID.randomUUID().toString(), type, now(), opening = opening))
    }

    private fun add(notice: Notice) {
        keep(notice)
        onAdded(notice)
    }

    @Synchronized
    private fun keep(notice: Notice) {
        val others = current.value.filterNot { notice.app != null && it.type == notice.type && it.app == notice.app }
        val sameType = others.filter { it.type == notice.type }
        val changed = others - sameType.dropLast(notice.type.quota - 1).toSet() + notice
        current.value = changed
        file.save(changed)
    }

    @Synchronized
    fun clear() {
        file.delete()
        current.value = emptyList()
    }
}

private fun withoutCodes(notices: JSONObject): JSONObject = notices

private fun withoutLostMode(notices: JSONObject): JSONObject = notices

private fun List<Notice>.toJson() = JSONObject().put(
    "notices",
    JSONArray(
        map {
            JSONObject()
                .put("id", it.id)
                .put("type", it.type.key)
                .put("createdAt", it.createdAt.toEpochMilli())
                .put("app", it.app)
                .put("opening", it.opening?.toJson())
        },
    ),
)

private fun JSONObject.toNotices(): List<Notice> = objects("notices").map { notice ->
    Notice(
        id = notice.getString("id"),
        type = NoticeType.entries.first { it.key == notice.getString("type") },
        createdAt = Instant.ofEpochMilli(notice.getLong("createdAt")),
        app = notice.getOrNull("app", JSONObject::getString),
        opening = notice.getOrNull("opening", JSONObject::getJSONObject)?.toOpening(),
    )
}

val UnlockChoice.key: String
    get() = when (this) {
        is UnlockChoice.For -> FOR_A_WHILE
        UnlockChoice.UntilNextSchedule -> UNTIL_NEXT_SCHEDULE
        UnlockChoice.UntilLockedAgain -> UNTIL_LOCKED_AGAIN
        UnlockChoice.PauseRules -> RULES_PAUSED
    }

val UnlockChoice.minutes: Long?
    get() = (this as? UnlockChoice.For)?.duration?.toMinutes()

val LiftedReason.key: String
    get() = reasonKeys.getValue(this)

private const val UNTIL_NEXT_SCHEDULE = "proximo_horario"
private const val UNTIL_LOCKED_AGAIN = "hasta_bloquear"
private const val RULES_PAUSED = "reglas_en_pausa"
private const val FOR_A_WHILE = "tiempo"

private val reasonKeys = mapOf(
    LiftedReason.ORDER to "orden",
    LiftedReason.DOWNTIME to "descanso",
    LiftedReason.SCHOOL to "escuela",
    LiftedReason.USAGE_ACCESS to "permiso_uso",
    LiftedReason.TOTAL_LIMIT to "limite_total",
    LiftedReason.APP_LIMIT to "limite_app",
    LiftedReason.LOST_MODE to "perdido",
)

private fun Opening.toJson() = JSONObject()
    .put("reason", reason?.key)
    .put("length", choice.key)
    .put("minutes", choice.minutes)

private fun JSONObject.toOpening(): Opening {
    val key = getOrNull("reason", JSONObject::getString)
    return Opening(
        reason = key?.let { reasonKeys.entries.first { entry -> entry.value == it }.key },
        choice = when (val length = getString("length")) {
            FOR_A_WHILE -> UnlockChoice.For(Duration.ofMinutes(getLong("minutes")))
            UNTIL_NEXT_SCHEDULE -> UnlockChoice.UntilNextSchedule
            UNTIL_LOCKED_AGAIN -> UnlockChoice.UntilLockedAgain
            RULES_PAUSED -> UnlockChoice.PauseRules
            else -> error("Unknown opening length: $length")
        },
    )
}
