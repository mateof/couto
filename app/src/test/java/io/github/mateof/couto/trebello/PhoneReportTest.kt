package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.LockReply
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.Opening
import io.github.mateof.couto.data.ReplyState
import io.github.mateof.couto.data.lastUnlock
import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Situation
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.engine.decide
import io.github.mateof.couto.monitor.DeviceSnapshot
import java.time.Duration
import java.time.ZonedDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

val PHONE_NOW: ZonedDateTime = ZonedDateTime.parse("2026-03-10T17:00:00+01:00[Europe/Madrid]")

val usedToday = DailyUsage(PHONE_NOW.toLocalDate(), Duration.ofSeconds(90), mapOf("video" to Duration.ofSeconds(90)))

fun decisionOf(state: LocalState, usage: DailyUsage = usedToday) = decide(
    Situation(
        now = PHONE_NOW,
        rules = state.rules,
        usage = usage,
        extra = state.extraOn(PHONE_NOW),
        lock = state.lock,
        unlock = state.unlock,
        apps = setOf("video"),
        essential = emptySet(),
        unreviewed = emptySet(),
        visible = emptySet(),
        hasUsageAccess = true,
        lostMode = state.lostMode,
    ),
)

fun phoneReport(state: LocalState = LocalState(), battery: Int = 80, usage: DailyUsage = usedToday, lastOpening: Notice? = null, tracking: String? = null): PhoneReport {
    val decision = decisionOf(state, usage)
    return reportOf(
        DeviceSnapshot(PHONE_NOW, decision, usage, hasUsageAccess = true, state = state, isScreenLocked = decision.screenLock != null),
        lastOpening,
        PhoneFacts("1.2.3", "15", "Model", battery, isCharging = false, network = "wifi", permissions = mapOf("uso" to "ok"), problems = listOf("problem"), tracking = tracking),
    )
}

fun assertSameJson(expected: String, actual: JSONObject) = assertEquals(JSONObject(expected).toMap(), JSONObject(actual.toString()).toMap())

class PhoneReportTest {
    private val now = PHONE_NOW.toInstant()

    private fun PhoneReport.section(name: String): JSONObject = status(now).getJSONObject(name)

    @Test
    fun `the status tells how the phone is with the names of the contract`() {
        val state = LocalState(
            rules = RuleSet(totalLimit = DailyLimit(60, 60)),
            lock = LockOrder("one", now.plusSeconds(60)),
            lockReply = LockReply("one", ReplyState.APPLIED, now),
            ruleVersions = mapOf("r1" to 7L),
            grants = listOf(TimeGrant("s1", now, null, Duration.ofMinutes(15))),
        )

        val status = phoneReport(state).status(now)

        assertEquals(now.toEpochMilli(), status.getLong("vistoEn"))
        assertSameJson("""{"modo":"orden","hasta":${now.plusSeconds(60).toEpochMilli()}}""", status.getJSONObject("pantalla"))
        assertSameJson("""{"id":"one","estado":"aplicado","en":${now.toEpochMilli()}}""", status.getJSONObject("bloqueo"))
        assertSameJson("""{"dia":"2026-03-10","limite":3600,"extra":900,"usado":90}""", status.getJSONObject("tiempo"))
        assertSameJson("""{"reglas":{"r1":7},"solicitudes":["s1"]}""", status.getJSONObject("aplicado"))
        assertEquals("""[{"texto":"problem"}]""", status.getJSONArray("errores").toString())
        assertEquals(listOf("wifi", "1.2.3", "15", "Model", "Europe/Madrid"), listOf("red", "versionApp", "android", "modelo", "zonaHoraria").map(status::getString))
        assertTrue(status.isNull("desbloqueo"))
    }

    @Test
    fun `the route is confirmed with its id only while it is being followed and it is news`() {
        assertFalse(phoneReport().section("aplicado").has("seguimiento"))
        assertEquals("7fa1", phoneReport(tracking = "7fa1").section("aplicado").getString("seguimiento"))
        assertNotEquals(phoneReport().standing, phoneReport(tracking = "7fa1").standing)
    }

    @Test
    fun `the battery and the time used are not news and a lock is`() {
        val usual = phoneReport()

        assertEquals(usual.standing, phoneReport(battery = 20, usage = usedToday.copy(total = Duration.ofMinutes(9))).standing)
        assertNotEquals(usual.standing, phoneReport(LocalState(lock = LockOrder("one"))).standing)
    }

    @Test
    fun `without a lock the screen is free or out of time`() {
        assertEquals("libre", phoneReport().section("pantalla").getString("modo"))
        assertEquals("limite_total", phoneReport(LocalState(rules = RuleSet(totalLimit = DailyLimit(1, 1)))).section("pantalla").getString("modo"))
    }

    @Test
    fun `a lost phone says so with the id it was asked and without its message or its phone`() {
        val status = phoneReport(LocalState(lock = LockOrder("one"), lostMode = LostMode("3c9", "Call us", "600 000 000"))).status(now)

        assertSameJson("""{"modo":"perdido","id":"3c9"}""", status.getJSONObject("pantalla"))
        assertFalse("Call us" in status.toString() || "600" in status.toString())
    }

    @Test
    fun `ending the lost mode is told in its notice and does not hide the unlock in effect`() {
        val unlock = Notice("n", NoticeType.OPENED_WITH_PIN, now, opening = Opening(LiftedReason.ORDER, UnlockChoice.PauseRules))
        val found = Notice("m", NoticeType.OPENED_WITH_PIN, now, opening = Opening(LiftedReason.LOST_MODE, UnlockChoice.UntilLockedAgain))

        assertEquals(unlock, listOf(unlock, found, Notice("o", NoticeType.PIN_FAILURES, now)).lastUnlock())
        assertSameJson("""{"tipo":"abierto_pin","ocurridoEn":${now.toEpochMilli()},"motivo":"perdido","duracion":"hasta_bloquear"}""", checkNotNull(noticeData(found) { it }))
    }

    @Test
    fun `an opening is told while it lasts and says if it was with a code`() {
        val opening = Notice("n", NoticeType.OPENED_WITH_CODE, now, opening = Opening(LiftedReason.ORDER, UnlockChoice.For(Duration.ofMinutes(15))))
        val paused = LocalState(lock = LockOrder("one"), unlock = AdminUnlock(pausedUntil = now.plusSeconds(900), pausedLockId = "one"))

        val told = phoneReport(paused, lastOpening = opening).section("desbloqueo")

        assertEquals("codigo", told.getString("con"))
        assertEquals("orden", told.getString("motivo"))
        assertEquals(now.plusSeconds(900).toEpochMilli(), told.getLong("hasta"))
        assertFalse(phoneReport(paused, lastOpening = opening.copy(type = NoticeType.OPENED_WITH_PIN)).section("desbloqueo").has("con"))
        assertTrue(phoneReport(paused.copy(unlock = AdminUnlock()), lastOpening = opening).status(now).isNull("desbloqueo"))
    }

    @Test
    fun `the usage of a day has only the apps that were used`() {
        val usage = usedToday.copy(apps = usedToday.apps + ("game" to Duration.ZERO), totalExtra = Duration.ofSeconds(30))

        assertSameJson("""{"dia":"2026-03-10","segundos":{"video":90},"total":90,"extra":30}""", usageData(usage))
    }

    @Test
    fun `a huge inventory keeps the apps of the user and fits in a batch`() {
        val apps = List(900) { InstalledApp("org.example.system$it", "ñ".repeat(200), isSystem = true, isEssential = false, isUnreviewed = false, installedAtMillis = 1) } +
            InstalledApp("org.example.mine", "Mine", isSystem = false, isEssential = false, isUnreviewed = true, installedAtMillis = 1)

        val data = inventoryData(apps)

        assertSameJson("""{"paquete":"org.example.mine","nombre":"Mine","sistema":false,"esencial":false,"pendiente":true,"instaladaEn":1}""", data.getJSONObject(0))
        assertEquals(120, data.getJSONObject(1).getString("nombre").length)
        assertTrue(data.toString().encodeToByteArray().size < 61 * 1024)
    }

    @Test
    fun `only the notices that the contract knows are sent`() {
        val inPanel = setOf(
            "pin_fallos", "app_nueva", "app_no_bloqueada", "regla_ignorada", "abierto_pin", "abierto_codigo", "permiso_uso", "hora_cambiada", "fallos_app", "codigo_usado",
        )

        val sent = NoticeType.entries.mapNotNull { noticeData(Notice("n", it, now, "video")) { "The video" }?.getString("tipo") }

        assertEquals(inPanel, sent.toSet())
    }

    @Test
    fun `a notice carries what happened and omits a reason that the contract does not know`() {
        val opened = Notice("n", NoticeType.OPENED_WITH_PIN, now, opening = Opening(LiftedReason.USAGE_ACCESS, UnlockChoice.For(Duration.ofMinutes(30))))

        val data = checkNotNull(noticeData(opened) { it })

        assertNull(data.opt("motivo"))
        assertEquals(30, data.getInt("minutos"))
        assertEquals("The video", noticeData(Notice("n", NoticeType.NEW_APP, now, "video")) { "The $it" }?.getString("nombre"))
    }
}
