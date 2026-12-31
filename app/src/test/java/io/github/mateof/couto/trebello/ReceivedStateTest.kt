package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.PanelOrder
import io.github.mateof.couto.data.RULES_LOST_LOCK_ID
import io.github.mateof.couto.data.RequestStatus
import io.github.mateof.couto.data.TimeRequest
import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.NewApps
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.Tracking
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReceivedStateTest {
    private val now = Instant.parse("2026-03-10T17:00:00Z")
    private val zone = ZoneId.of("Europe/Madrid")
    private val rules = RuleSet(apps = mapOf("game" to AppAccess.BLOCKED))
    private val before = LocalState(isSetUp = true, rules = rules)

    private fun record(id: String, data: String, updatedAt: Long = 1) =
        """{"id":"$id","version":1,"updatedAt":$updatedAt,"data":$data}"""

    private fun body(
        rules: List<String> = emptyList(),
        order: String? = null,
        requests: List<String> = emptyList(),
        truncated: String = "[]",
    ): JSONObject {
        val device = record("d1", if (order == null) "{}" else """{"nombre":"Phone","bloqueo":$order}""")
        return JSONObject(
            """{"serverTime":1,"truncated":$truncated,"collections":{"dispositivos":[$device],"zonas":[],"mensajes":[],"ordenes":[],
            "reglas":[${rules.joinToString()}],"solicitudes":[${requests.joinToString()}]}}""",
        )
    }

    private fun read(body: JSONObject) = checkNotNull(readState(body, "d1"))

    private fun readRules(vararg rules: String) = checkNotNull(read(body(rules.toList())).rules).rules

    private fun order(id: String, isActive: Boolean = true, until: Instant? = null, askedAt: Instant = now) =
        """{"id":"$id","activo":$isActive,"hasta":${until?.toEpochMilli()},"pedidoEn":${askedAt.toEpochMilli()}}"""

    private fun LocalState.after(order: String) = receiving(read(body(order = order)), now, emptySet())

    @Test
    fun `every kind of rule of the contract is understood`() {
        val received = read(
            body(
                listOf(
                    record("r1", """{"tipo":"app","paquete":"chat","acceso":"siempre","activa":true}"""),
                    record("r2", """{"tipo":"app","paquete":"game","acceso":"bloqueada"}"""),
                    record("r3", """{"tipo":"app","paquete":"music","acceso":"permitida"}"""),
                    record("r4", """{"tipo":"limite","paquete":"video","laborable":0,"finde":1440}"""),
                    record("r5", """{"tipo":"total","laborable":60,"finde":null}"""),
                    record("r6", """{"tipo":"horario","nombre":"Clase","clase":"escuela","dias":[1,7],"empieza":"08:30","termina":"14:00","permitidas":["chat"]}"""),
                    record("r7", """{"tipo":"nuevas","nuevas":"permitir"}"""),
                ),
            ),
        )

        assertEquals(
            RuleSet(
                apps = mapOf("chat" to AppAccess.ALWAYS, "game" to AppAccess.BLOCKED, "music" to AppAccess.ALLOWED),
                appLimits = mapOf("video" to DailyLimit(0, 1440)),
                totalLimit = DailyLimit(60, null),
                schedules = listOf(
                    Schedule(
                        "r6", "Clase", ScheduleKind.SCHOOL, setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY),
                        LocalTime.of(8, 30), LocalTime.of(14, 0), setOf("chat"),
                    ),
                ),
                newApps = NewApps.ALLOW,
            ),
            received.rules?.rules,
        )
        assertEquals(emptyList<String>(), received.problems)
    }

    @Test
    fun `a route that cannot be understood is told and changes neither the lock nor the route there was`() {
        val following = before.copy(tracking = Tracking("one", Duration.ofMinutes(1)))
        listOf("""{"activo":"yes","id":"2"}""", """{"activo":true}""", """{"activo":true,"id":"2","cada":29}""", """{"activo":true,"id":"2","cada":3601}""", "[]").forEach { asked ->
            val body = body(order = order("lock"))
            body.getJSONObject("collections").getJSONArray("dispositivos").getJSONObject(0).getJSONObject("data").put("seguimiento", JSONTokener(asked).nextValue())

            val received = read(body)
            val after = following.receiving(received, now, emptySet())

            assertEquals(asked, 1, received.problems.size)
            assertEquals(asked, following.tracking, after.tracking)
            assertEquals(asked, "lock", after.lock?.id)
        }
    }

    private fun lost(asked: String): JSONObject = body(order = order("lock")).apply {
        getJSONObject("collections").getJSONArray("dispositivos").getJSONObject(0).getJSONObject("data").put("perdido", JSONTokener(asked).nextValue())
    }

    private fun LocalState.afterLost(asked: String) = receiving(read(lost(asked)), now, emptySet())

    @Test
    fun `a lost phone keeps the message and the phone of the contract until the panel ends it`() {
        val message = "m".repeat(200)

        val lost = before.afterLost("""{"activo":true,"id":"3c9","desde":1,"mensaje":"$message","telefono":"+34 (600) 000-000"}""")

        assertEquals(LostMode("3c9", message, "+34 (600) 000-000"), lost.lostMode)
        assertEquals(LostMode("3c9"), before.afterLost("""{"activo":true,"id":"3c9","mensaje":"","telefono":null}""").lostMode)
        assertNull(lost.afterLost("""{"activo":false,"id":"3c9"}""").lostMode)
        assertNull(lost.afterLost("null").lostMode)
    }

    @Test
    fun `a lost mode opened with the PIN does not come back and a new one does`() {
        val asked = { id: String -> """{"activo":true,"id":"$id"}""" }
        val opened = before.afterLost(asked("one")).openingLostMode("one")

        assertNull(opened.lostMode)
        assertNull(opened.afterLost(asked("one")).lostMode)
        val second = opened.afterLost(asked("two"))
        assertEquals("two", second.lostMode?.id)
        assertEquals("two", second.openingLostMode("one").lostMode?.id)
        assertNull(second.openingLostMode("two").afterLost(asked("one")).lostMode)
    }

    @Test
    fun `a lost mode that cannot be understood is told without its content and keeps the one there was`() {
        val lost = before.copy(lostMode = LostMode("old", "Hello", "600"))
        val wrong = mapOf(
            """{"activo":"yes","id":"2"}""" to "activo",
            """{"activo":true}""" to "id",
            "[]" to "perdido",
        )

        wrong.forEach { (asked, field) ->
            val received = read(lost(asked))

            assertEquals(asked, listOf("dispositivos/d1: $field"), received.problems)
            assertEquals(asked, lost.lostMode, lost.receiving(received, now, emptySet()).lostMode)
            assertEquals(asked, "lock", lost.receiving(received, now, emptySet()).lock?.id)
        }
    }

    @Test
    fun `a lost mode with a message or a phone that cannot be used starts without it and tells it without its content`() {
        val lost = before.copy(lostMode = LostMode("old", "Hello", "600"))
        val phones = listOf("*#06#", "600,1", "600;1", "600*1", "600#", "tel:600", "٦٠٠", "()", "600\\n1", "6".repeat(21)).map { "\"$it\"" } + "600"
        val messages = listOf("\"${"m".repeat(201)}\"", "7")

        phones.forEach { phone ->
            val received = read(lost("""{"activo":true,"id":"2","mensaje":"Call us","telefono":$phone}"""))
            assertEquals(phone, listOf("dispositivos/d1: telefono"), received.problems)
            assertEquals(phone, LostMode("2", "Call us"), lost.receiving(received, now, emptySet()).lostMode)
        }
        messages.forEach { message ->
            val received = read(lost("""{"activo":true,"id":"2","mensaje":$message,"telefono":"600"}"""))
            assertEquals(message, listOf("dispositivos/d1: mensaje"), received.problems)
            assertEquals(message, LostMode("2", phone = "600"), lost.receiving(received, now, emptySet()).lostMode)
        }
        val both = read(lost("""{"activo":true,"id":"2","mensaje":7,"telefono":7}"""))
        assertEquals(listOf("dispositivos/d1: mensaje", "dispositivos/d1: telefono"), both.problems)
        assertEquals(LostMode("2"), both.lostMode?.lostMode)
    }

    @Test
    fun `a rule of the device wins over the one of the child although it is older`() {
        val merged = readRules(
            record("r1", """{"tipo":"limite","paquete":"video","laborable":30,"finde":30}""", updatedAt = 9),
            record("r2", """{"tipo":"limite","paquete":"video","laborable":90,"finde":90,"dispositivo":"d1"}""", updatedAt = 1),
            record("r3", """{"tipo":"total","laborable":60,"finde":60}"""),
        )

        assertEquals(mapOf("video" to DailyLimit(90, 90)), merged.appLimits)
        assertEquals(DailyLimit(60, 60), merged.totalLimit)
    }

    @Test
    fun `a rule of the device with both limits empty removes the inherited one`() {
        val merged = readRules(
            record("r1", """{"tipo":"limite","paquete":"video","laborable":30,"finde":30}"""),
            record("r2", """{"tipo":"limite","paquete":"video","laborable":null,"finde":null,"dispositivo":"d1"}"""),
            record("r3", """{"tipo":"total","laborable":60,"finde":60}"""),
            record("r4", """{"tipo":"total","dispositivo":"d1"}"""),
        )

        assertEquals(RuleSet(), merged)
    }

    @Test
    fun `among repeated rules the last changed wins and then the greatest id`() {
        val access = { id: String, value: String, at: Long -> record(id, """{"tipo":"app","paquete":"game","acceso":"$value"}""", at) }

        assertEquals(AppAccess.BLOCKED, readRules(access("a", "bloqueada", 5), access("b", "permitida", 4)).apps["game"])
        assertEquals(AppAccess.ALLOWED, readRules(access("b", "permitida", 5), access("a", "bloqueada", 5)).apps["game"])
    }

    @Test
    fun `schedules of the child and of the device are added`() {
        val schedule = { id: String, more: String ->
            record(id, """{"tipo":"horario","clase":"descanso","dias":[1],"empieza":"22:00","termina":"07:00"$more}""")
        }

        assertEquals(listOf("a", "b"), readRules(schedule("a", ""), schedule("b", ""","dispositivo":"d1"""")).schedules.map { it.id })
    }

    @Test
    fun `a rule that is not understood is skipped and told and the others apply`() {
        val wrong = mapOf(
            "tipo" to """{"tipo":"futuro"}""",
            "acceso" to """{"tipo":"app","paquete":"x","acceso":"quizas"}""",
            "paquete" to """{"tipo":"app","acceso":"bloqueada"}""",
            "laborable" to """{"tipo":"total","laborable":"60"}""",
            "finde" to """{"tipo":"total","finde":1441}""",
            "dias" to """{"tipo":"horario","clase":"descanso","dias":[8],"empieza":"22:00","termina":"07:00"}""",
            "empieza" to """{"tipo":"horario","clase":"descanso","dias":[1],"empieza":"25:00","termina":"07:00"}""",
            "permitidas" to """{"tipo":"horario","clase":"descanso","dias":[1],"empieza":"22:00","termina":"07:00","permitidas":[1]}""",
            "nuevas" to """{"tipo":"nuevas","nuevas":3}""",
        )
        val good = record("ok", """{"tipo":"app","paquete":"game","acceso":"bloqueada"}""")

        val received = read(body(wrong.map { (field, data) -> record(field, data) } + good))

        assertEquals(rules, received.rules?.rules)
        assertEquals(wrong.keys.map { "reglas/$it: $it" }, received.problems)
    }

    @Test
    fun `web rules wait for another version without being an error`() {
        val received = read(body(listOf(record("r1", """{"tipo":"web","web":{"modo":"lista"}}"""))))

        assertEquals(RuleSet(), received.rules?.rules)
        assertEquals(emptyList<String>(), received.problems)
    }

    @Test
    fun `an incomplete answer never empties the rules`() {
        val incomplete = listOf(
            body(truncated = """["reglas"]"""),
            body().apply { getJSONObject("collections").remove("reglas") },
            body().apply { getJSONObject("collections").put("reglas", "none") },
            body().apply { getJSONObject("collections").put("reglas", JSONObject.NULL) },
        )

        incomplete.forEach {
            val received = read(it)
            assertEquals(rules, before.receiving(received, now, emptySet()).rules)
            assertEquals(listOf("reglas"), received.problems)
        }
        assertEquals(RuleSet(), before.receiving(read(body()), now, emptySet()).rules)
    }

    @Test
    fun `a list where no rule is understood keeps the ones the phone had`() {
        val unknown = record("r1", """{"tipo":"app","paquete":"x","acceso":"quizas"}""")
        val withoutVersion = """{"id":"r2","updatedAt":1,"data":{"tipo":"app","paquete":"x","acceso":"bloqueada"}}"""

        listOf(listOf("null"), listOf("1"), listOf("{}"), listOf(unknown), listOf(withoutVersion), listOf("null", "1", "{}", unknown, withoutVersion)).forEach {
            val received = read(body(it))

            assertEquals("$it", rules, before.receiving(received, now, emptySet()).rules)
            assertEquals("$it", true, "reglas" in received.problems)
        }
    }

    @Test
    fun `among rules that are not understood the good ones apply`() {
        val good = record("r1", """{"tipo":"app","paquete":"good","acceso":"bloqueada"}""")

        assertEquals(mapOf("good" to AppAccess.BLOCKED), before.receiving(read(body(listOf("null", "1", "{}", good))), now, emptySet()).rules.apps)
    }

    @Test
    fun `web and inactive rules are understood although they apply nothing`() {
        val inactive = record("r1", """{"tipo":"app","paquete":"game","acceso":"bloqueada","activa":false}""")
        val web = record("r2", """{"tipo":"web","web":{"modo":"lista"}}""")

        listOf(inactive, web).forEach { assertEquals(RuleSet(), before.receiving(read(body(listOf(it, "null"))), now, emptySet()).rules) }
    }

    @Test
    fun `without collections there is no state`() {
        assertNull(readState(JSONObject("{}"), "d1"))
        assertNull(readState(JSONObject("""{"collections":[]}"""), "d1"))
    }

    @Test
    fun `a lock from the panel applies ends the pauses and is not repeated once opened with the PIN`() {
        val until = now.plusSeconds(3_600)
        val paused = before.copy(unlock = AdminUnlock(areRulesPaused = true))

        val locked = paused.after(order("one", until = until))
        assertEquals(LockOrder("one", until), locked.lock)
        assertEquals(AdminUnlock(), locked.unlock)

        val opened = locked.copy(unlock = AdminUnlock(pausedUntil = until, liftedLocks = setOf("one")))
        assertEquals(opened, opened.after(order("one", until = until)))
        assertEquals(LockOrder("two"), opened.after(order("two")).lock)
    }

    @Test
    fun `unlocking from the panel only removes the lock`() {
        val locked = before.after(order("one"))

        val opened = locked.after(order("two", isActive = false))

        assertNull(opened.lock)
        assertEquals(rules, before.receiving(read(body(rules = listOf(record("r", """{"tipo":"app","paquete":"game","acceso":"bloqueada"}""")), order = order("two", isActive = false))), now, emptySet()).rules)
    }

    @Test
    fun `an old unlock found when linking does not open a lock made on the phone`() {
        val locked = before.copy(lock = LockOrder("local"))

        assertEquals(LockOrder("local"), locked.after(order("old", isActive = false)).lock)
    }

    @Test
    fun `an order asked before the lock made on the phone does not weaken it and a later one does`() {
        val locked = before.copy(lock = LockOrder("local"), lockedHereAt = now, panelOrder = PanelOrder("zero", true, null, null))

        listOf(true, false).forEach {
            assertEquals(LockOrder("local"), locked.after(order("one", it, until = now.plusSeconds(60), askedAt = now.minusSeconds(60))).lock)
        }
        assertNull(locked.after(order("two", isActive = false, askedAt = now.plusSeconds(60))).lock)
    }

    @Test
    fun `an order that already ended does not replace the lock of the phone`() {
        val locked = before.copy(lock = LockOrder("local"))

        assertEquals(LockOrder("local"), locked.after(order("one", until = now)).lock)
    }

    @Test
    fun `an order that is not understood or missing keeps the lock`() {
        val locked = before.after(order("one"))

        listOf("null", "3", "{}", """{"id":"two"}""", """{"id":"two","activo":"no"}""", """{"id":"two","activo":false,"hasta":"x"}""")
            .forEach { assertEquals(it, LockOrder("one"), locked.after(it).lock) }
    }

    @Test
    fun `the rules of the panel end the lock of the lost rules`() {
        val lost = LocalState(isSetUp = true, lock = LockOrder(RULES_LOST_LOCK_ID), areRulesLost = true)

        assertEquals(LocalState(isSetUp = true), lost.receiving(read(body()), now, emptySet()))
        assertEquals(LockOrder(RULES_LOST_LOCK_ID), lost.receiving(read(body(truncated = """["reglas"]""")), now, emptySet()).lock)
    }

    private fun request(id: String, minutes: Int?, answeredAt: Instant, status: String = "aprobada", app: String? = null) = record(
        id,
        JSONObject().put("pedidaEn", answeredAt.toEpochMilli() - 1).put("minutos", 30).put("estado", status).put("concedidos", minutes).put("contestadaEn", answeredAt.toEpochMilli()).put("concedidoPaquete", app).toString(),
    )

    private fun LocalState.extraAfter(vararg requests: String, truncated: String = "[]") =
        receiving(read(body(requests = requests.toList(), truncated = truncated)), now, emptySet())

    @Test
    fun `the extra time is what was approved today plus what was given with the PIN`() {
        val today = now.atZone(zone)
        val given = before.copy(extra = ExtraTime(today.toLocalDate(), total = Duration.ofMinutes(15)))

        val received = arrayOf(
            request("s1", 30, now),
            request("s2", 10, now, app = "video"),
            request("s3", 60, now, status = "rechazada"),
            request("s4", 60, now, status = "pendiente"),
            request("s5", 60, Instant.parse("2026-03-09T22:59:00Z")),
            request("s6", 5, Instant.parse("2026-03-09T23:01:00Z")),
        )

        val state = given.extraAfter(*received)

        assertEquals(
            ExtraTime(today.toLocalDate(), Duration.ofMinutes(50), mapOf("video" to Duration.ofMinutes(10))),
            state.extraOn(today),
        )
        assertEquals(state, state.extraAfter(*received))
    }

    @Test
    fun `when only the last requests arrive the others keep their time`() {
        val state = before.extraAfter(request("s1", 30, now), request("s2", 10, now))

        assertEquals(listOf("s1"), state.extraAfter(request("s2", 10, now, status = "rechazada"), truncated = """["solicitudes"]""").grants.map { it.requestId })
        assertEquals(emptyList<String>(), state.extraAfter().grants.map { it.requestId })
    }

    @Test
    fun `an approved request without its minutes is told and gives nothing`() {
        val received = read(body(requests = listOf(request("s1", null, now))))

        assertEquals(listOf("solicitudes/s1: concedidos"), received.problems)
        assertEquals(emptyList<Any>(), received.requests?.grants)
    }

    private fun asked(id: String, askedAt: Instant, status: String = "pendiente", more: String = "") =
        record(id, """{"minutos":30,"pedidaEn":${askedAt.toEpochMilli()},"estado":"$status","origen":"movil"$more}""")

    private fun LocalState.requestsAfter(vararg requests: String, unsent: Set<Instant> = emptySet(), truncated: String = "[]") =
        receiving(read(body(requests = requests.toList(), truncated = truncated)), now, unsent).requests

    @Test
    fun `a request of the phone shows its answer and is never listed twice`() {
        val waiting = before.copy(requests = listOf(TimeRequest(now, null, 30)))

        assertEquals(waiting.requests, waiting.requestsAfter(asked("s1", now)))
        assertEquals(
            listOf(TimeRequest(now, null, 30, RequestStatus.APPROVED, 15, now.plusSeconds(9))),
            waiting.requestsAfter(asked("s1", now, "aprobada", ""","concedidos":15,"contestadaEn":${now.plusSeconds(9).toEpochMilli()}""")),
        )
        assertEquals(RequestStatus.REJECTED, waiting.requestsAfter(asked("s1", now, "rechazada")).single().status)
    }

    @Test
    fun `a request not sent yet or not listed for lack of room stays and one deleted in the panel goes`() {
        val old = now - Duration.ofDays(5)
        val waiting = before.copy(requests = listOf(TimeRequest(old, null, 15), TimeRequest(now, "video", 30)))

        assertEquals(waiting.requests, waiting.requestsAfter(unsent = setOf(old, now)))
        assertEquals(listOf(now), waiting.requestsAfter(truncated = """["solicitudes"]""").map { it.askedAt })
        assertEquals(emptyList<TimeRequest>(), waiting.requestsAfter())
    }

    @Test
    fun `a request that the server refused stays until it is old`() {
        val refused = before.copy(requests = listOf(TimeRequest(now, null, 30, RequestStatus.NOT_ACCEPTED), TimeRequest(now - Duration.ofDays(3), null, 30, RequestStatus.NOT_ACCEPTED)))

        assertEquals(listOf(now), refused.requestsAfter().map { it.askedAt })
    }

    @Test
    fun `extra time given in the panel is not a request of the phone`() {
        assertEquals(emptyList<TimeRequest>(), before.requestsAfter(record("s1", """{"origen":"panel","estado":"aprobada","concedidos":30,"contestadaEn":${now.toEpochMilli()}}""")))
    }

    @Test
    fun `the versions of the applied rules are kept to tell the panel`() {
        val rule = """{"id":"r1","version":7,"updatedAt":1,"data":{"tipo":"app","paquete":"game","acceso":"bloqueada"}}"""

        assertEquals(mapOf("r1" to 7L), before.receiving(read(body(rules = listOf(rule))), now, emptySet()).ruleVersions)
    }

    @Test
    fun `no strange value in any place breaks the reading`() {
        val good = body(
            rules = listOf(
                record("r1", """{"tipo":"app","paquete":"game","acceso":"bloqueada","activa":true,"dispositivo":"d1"}"""),
                record("r2", """{"tipo":"horario","nombre":"N","clase":"escuela","dias":[1],"empieza":"08:30","termina":"14:00","permitidas":["chat"]}"""),
                record("r3", """{"tipo":"limite","paquete":"video","laborable":1,"finde":2}"""),
            ),
            order = order("one", until = now),
            requests = listOf(request("s1", 30, now, app = "video")),
        ).toString()
        val strange = listOf(JSONObject.NULL, true, -1, Long.MAX_VALUE, 1.5, "", "x", JSONArray(), JSONObject(), JSONArray("[null,1,{}]"))

        pathsOf(JSONObject(good)).forEach { path ->
            strange.forEach { value ->
                val changed = JSONObject(good).also { it.replace(path, value) }
                readState(changed, "d1")?.let { before.receiving(it, now, emptySet()) }
            }
        }
        assertNotNull(readState(JSONObject(good), "d1"))
        repeat(2_000) { seed ->
            val random = Random(seed)
            val cut = good.toCharArray().also { text -> repeat(3) { text[random.nextInt(text.size)] = "{}[]\",:019ax".random(random) } }
            val json = runCatching { JSONObject(String(cut)) }.getOrNull()
            json?.let { readState(it, "d1") }?.let { before.receiving(it, now, emptySet()) }
        }
    }

    private fun pathsOf(value: Any?): List<List<Any>> = when (value) {
        is JSONObject -> value.keys().asSequence().toList().flatMap { key -> listOf(listOf(key)) + pathsOf(value.get(key)).map { listOf<Any>(key) + it } }
        is JSONArray -> List(value.length()) { it }.flatMap { index -> listOf(listOf(index)) + pathsOf(value.get(index)).map { listOf<Any>(index) + it } }
        else -> emptyList()
    }

    private fun JSONObject.replace(path: List<Any>, value: Any) {
        val parent = path.dropLast(1).fold(this as Any) { node, step -> if (node is JSONObject) node.get(step as String) else (node as JSONArray).get(step as Int) }
        if (parent is JSONObject) parent.put(path.last() as String, value) else (parent as JSONArray).put(path.last() as Int, value)
    }
}
