package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.Tracking
import io.github.mateof.couto.location.TrackLog
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.monitor.CrashGuard
import io.github.mateof.couto.security.BootTime
import io.github.mateof.couto.security.CodeResult
import io.github.mateof.couto.security.PinResult
import io.github.mateof.couto.security.PinVault
import io.github.mateof.couto.trebello.LinkStore
import io.github.mateof.couto.trebello.NOTICES
import io.github.mateof.couto.trebello.ORDERS
import io.github.mateof.couto.trebello.Outbox
import io.github.mateof.couto.trebello.STATUS
import io.github.mateof.couto.trebello.TestBox
import io.github.mateof.couto.trebello.TestPhone
import io.github.mateof.couto.trebello.trebelloIn
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedFormatsTest {
    private val formats = listOf("adde9f1", "52bf361")
    private val videoMillis = mapOf("adde9f1" to 18_971L, "52bf361" to 19_049L)

    private fun installed(format: String) = TestStorage().apply {
        val names = File(checkNotNull(SavedFormatsTest::class.java.getResource("/formats/$format")).toURI()).list()!!
        install(format, *names)
    }

    private fun TestStorage.vault() =
        PinVault(open(), { BootTime(3, Duration.ofHours(2), Instant.parse("2027-01-10T10:00:00Z")) }, {})

    @Test
    fun `the rules of every published format are kept`() = (formats + "1ab2744").forEach { format ->
        val test = installed(format)

        repeat(2) {
            val state = StateStore(test.open()) { true }.state.value

            assertFalse(format, state.areRulesLost)
            assertEquals(AppAccess.BLOCKED, state.rules.apps["com.android.vending"])
            assertEquals(DailyLimit(30, 30), state.rules.appLimits["org.example.video"])
            assertEquals(DailyLimit(120, 120), state.rules.totalLimit)
            assertEquals("Dormir", state.rules.schedules.single().name)
            assertEquals(Duration.ofMinutes(5), state.extra?.apps?.get("org.example.video"))
        }
    }

    @Test
    fun `the state of 1ab2744 has nothing from the panel and a Couto without it will not touch it once changed`() {
        val test = installed("1ab2744")
        val store = StateStore(test.open()) { true }
        assertNull(store.state.value.panelOrder)
        assertEquals(emptyList<TimeGrant>(), store.state.value.grants)

        store.update { it.copy(lockedHereAt = Instant.EPOCH) }

        assertEquals(6, JSONObject(File(test.main, "state.json").readText()).getInt("version"))
    }

    @Test
    fun `a phone linked with 6442a69 keeps its lock its extra time and its link and has no codes yet`() {
        val test = installed("6442a69")

        repeat(2) {
            val store = StateStore(test.open()) { true }
            val links = LinkStore(test.open(), TestBox())
            val link = checkNotNull(links.link.value)

            assertFalse(store.state.value.areRulesLost)
            assertEquals(LockOrder("it8iyr5t"), store.state.value.lock)
            assertEquals("it8iyr5t", store.state.value.panelOrder?.id)
            assertEquals(Duration.ofMinutes(10), store.state.value.grants.single().amount)
            assertNull(store.state.value.lockReply)
            assertEquals(emptyList<TimeRequest>(), store.state.value.requests)
            assertFalse(link.isRevoked || link.hasUnlockCodes || link.isUnlockKeySent)
            assertNull(links.unlockKey())
            store.update { it.copy(lockedHereAt = Instant.EPOCH) }
        }
    }

    @Test
    fun `a phone linked with c4d6782 keeps its keys and its codes and the next link has its own key`() {
        val test = installed("c4d6782")

        val link = checkNotNull(LinkStore(test.open(), TestBox()).link.value)

        assertEquals("trebello", link.keyAlias)
        assertTrue(link.hasUnlockCodes)
        assertEquals("trebello", LinkStore(installed("6442a69").open(), TestBox()).link.value?.keyAlias)
    }

    @Test
    fun `what eb07348 had not sent yet is kept and the answers to orders are added to it`() {
        val test = installed("eb07348")
        Outbox(test.open()) { 0 }.put(ORDERS, "one", JSONObject().put("estado", "enviada"))

        val waiting = Outbox(test.open()) { 0 }.waiting

        assertEquals(listOf(NOTICES to "a027f4e2-c215-431b-b248-5cb33b4061a1", ORDERS to "one"), waiting.map { it.collection to it.key })
        assertEquals("pin_fallos", JSONObject(waiting.first().data).getString("tipo"))
    }

    @Test
    fun `eb07348 does not write over the answers to orders that it cannot send`() {
        val test = installed("eb07348")
        Outbox(test.open()) { 0 }.put(ORDERS, "one", JSONObject().put("estado", "enviada"))
        val older = test.open().overwrittenFile("outbox.json", Format<JSONObject>({ it }, { it }), slotBytes = 512 * 1024)

        older.read()
        older.save(JSONObject())

        assertEquals(2, Outbox(test.open()) { 0 }.waiting.size)
    }

    @Test
    fun `a phone linked with eb07348 keeps its link its rules and its notices`() {
        val test = installed("eb07348")

        val state = StateStore(test.open()) { true }.state.value

        assertFalse(state.areRulesLost)
        assertEquals(AppAccess.BLOCKED, state.rules.apps["org.example.video"])
        assertFalse(checkNotNull(LinkStore(test.open(), TestBox()).link.value).isRevoked)
        assertEquals(listOf(NoticeType.APP_NOT_BLOCKED, NoticeType.PIN_FAILURES), NoticeLog(test.open()) { Instant.EPOCH }.notices.value.map { it.type })
    }

    @Test
    fun `a phone linked with bf431a4 keeps everything and follows no route`() {
        val test = installed("bf431a4")

        val store = StateStore(test.open()) { true }

        assertFalse(store.state.value.areRulesLost)
        assertEquals(AppAccess.BLOCKED, store.state.value.rules.apps["org.example.video"])
        assertEquals("thi98mvv", store.state.value.lockReply?.orderId)
        assertNull(store.state.value.tracking ?: store.state.value.locatedAt)
        assertFalse(store.state.value.isLocationBorrowed)
        assertFalse(checkNotNull(LinkStore(test.open(), TestBox()).link.value).isRevoked)
        assertEquals(listOf(ORDERS, ORDERS, STATUS), Outbox(test.open()) { 0 }.waiting.map { it.collection })
        val changed = store.state.value.copy(tracking = Tracking("7fa1", Duration.ofSeconds(30)), locatedAt = Instant.EPOCH, isLocationBorrowed = true)
        store.update { changed }
        assertEquals(changed, StateStore(test.open()) { true }.state.value)
        assertEquals(6, JSONObject(File(test.main, "state.json").readText()).getInt("version"))
    }

    @Test
    fun `a phone that 5d8eef2 was following keeps its route and shows the last request until it is seen`() {
        val test = installed("5d8eef2")
        val storage = test.open()
        val store = StateStore(storage) { true }

        assertEquals(Tracking("r1", Duration.ofSeconds(30)), store.state.value.tracking)
        assertTrue(store.state.value.isLocationBorrowed)
        val askedAt = Instant.ofEpochMilli(1_798_674_487_119)
        assertEquals(askedAt, store.state.value.askedLocationToShow(askedAt + Duration.ofDays(2)))
        assertNotNull(TrackLog(storage) { ZoneId.of("Europe/Madrid") }.last)
        val changed = store.state.value.copy(locatedSeenAt = askedAt)
        store.update { changed }
        assertEquals(changed, StateStore(test.open()) { true }.state.value)
    }

    @Test
    fun `a phone that 0727e6a locked and followed stays so and is not lost`() {
        val test = installed("0727e6a")

        val store = StateStore(test.open()) { true }

        val state = store.state.value
        assertFalse(state.areRulesLost)
        assertEquals(LockOrder("L1"), state.lock)
        assertEquals(Tracking("r1", Duration.ofSeconds(30)), state.trackingInForce)
        assertNull(state.lostMode ?: state.alarmVolumeBefore)
        assertEquals(emptySet<String>(), state.openedLostModes)
        val changed = state.copy(lostMode = LostMode("3c9", "Call us", "600 000 000"), openedLostModes = setOf("older"), alarmVolumeBefore = 4)
        store.update { changed }
        assertEquals(changed, StateStore(test.open()) { true }.state.value)
        assertEquals(6, JSONObject(File(test.main, "state.json").readText()).getInt("version"))
    }

    @Test
    fun `the hour that 0727e6a had sent gets a key of its own once and is not sent again until it grows`() {
        val test = installed("0727e6a")
        val zone = { ZoneId.of("Europe/Madrid") }
        val track = TrackLog(test.open(), zone)
        val last = checkNotNull(track.last)
        assertFalse(track.hasWaiting)
        val saved = File(test.main, "track-49.json").readText()

        TrackLog(test.open(), zone).add(last.copy(at = last.at.plusSeconds(30)))

        val hour = TrackLog(test.open(), zone).waiting().single()
        assertEquals("2026-12-31T01-" + JSONObject(saved).getString("suffix"), hour.key)
        assertEquals(4, JSONObject(hour.data).getJSONArray("puntos").length())
        assertEquals(2, JSONObject(saved).getInt("version"))
    }

    @Test
    fun `the hour that 0727e6a had sent is sent with the key that is saved without restarting`() {
        val test = installed("0727e6a")
        val track = TrackLog(test.open()) { ZoneId.of("Europe/Madrid") }
        val saved = JSONObject(File(test.main, "track-49.json").readText())
        val last = checkNotNull(track.last)

        track.add(last.copy(at = last.at.plusSeconds(30)))

        assertEquals("2026-12-31T01-" + saved.getString("suffix"), track.waiting().single().key)
        assertTrue(saved.getString("suffix").isNotEmpty())
    }

    @Test
    fun `the orders that bf431a4 left halfway are not done again`() {
        val test = installed("bf431a4")
        val storage = test.open()
        val outbox = Outbox(storage) { 0 }

        trebelloIn(storage, StateStore(storage) { true }, LinkStore(storage, TestBox()), outbox, TestPhone()) { 0 }

        assertTrue(outbox.waiting.none { it.collection == ORDERS })
        val answers = JSONObject(File(test.main, "orders.json").readText()).getJSONArray("orders").let { list -> List(list.length()) { list.getJSONObject(it).getString("answer") } }
        assertEquals(listOf("confirmada", "confirmada", "fallida", "fallida"), answers.map { JSONObject(it).getString("estado") })
    }

    @Test
    fun `the notices of 6442a69 are kept and an opening with a code is added to them`() {
        val test = installed("6442a69")

        NoticeLog(test.open()) { Instant.EPOCH }.addOpening(Opening(LiftedReason.ORDER, UnlockChoice.UntilLockedAgain), isWithCode = true)

        assertEquals(
            listOf(NoticeType.APP_NOT_BLOCKED, NoticeType.OPENED_WITH_PIN, NoticeType.OPENED_WITH_CODE),
            NoticeLog(test.open()) { Instant.EPOCH }.notices.value.map { it.type },
        )
    }

    @Test
    fun `a Couto that does not know the openings with a code does not write over them`() {
        val test = installed("6442a69")
        NoticeLog(test.open()) { Instant.EPOCH }.addOpening(Opening(LiftedReason.ORDER, UnlockChoice.UntilLockedAgain), isWithCode = true)
        val saved = NoticeLog(test.open()) { Instant.EPOCH }.notices.value
        val older = test.open().overwrittenFile(
            name = "notices.json",
            format = Format<JSONObject>({ it }, { json -> json.takeUnless { "abierto_codigo" in it.toString() } ?: throw NoSuchElementException() }),
            slotBytes = 128 * 1024,
        )

        older.read()
        older.save(JSONObject().put("notices", JSONArray()))

        assertEquals(saved, NoticeLog(test.open()) { Instant.EPOCH }.notices.value)
    }

    @Test
    fun `everything the phone tells the panel survives being saved`() {
        val test = TestStorage()
        val state = LocalState(
            isSetUp = true,
            lockReply = LockReply("one", ReplyState.FAILED, Instant.EPOCH, "error"),
            ruleVersions = mapOf("r1" to 7L),
            requests = RequestStatus.entries.map { TimeRequest(Instant.EPOCH, "video", 30, it, 15, Instant.EPOCH) } + TimeRequest(Instant.EPOCH, null, 15),
        )

        StateStore(test.open()) { true }.update { state }

        assertEquals(state, StateStore(test.open()) { true }.state.value)
    }

    @Test
    fun `the PIN the code and the failed attempts of every published format are kept`() = formats.forEach { format ->
        val test = installed(format)

        assertEquals(format, PinResult.Wrong(3), test.vault().verify("111111"))
        assertEquals(format, PinResult.Correct, test.vault().verify("482913"))
        assertEquals(format, CodeResult.CORRECT, test.vault().checkRecoveryCode("ABCDEFGHJKMNPQRS"))
    }

    @Test
    fun `the usage and the notices of every published format are kept and still are after saving`() = formats.forEach { format ->
        val test = installed(format)
        val usage = test.open().usageFile()
        val record = checkNotNull(usage.read().valueOrNull())
        usage.save(record)
        NoticeLog(test.open()) { Instant.EPOCH }.add(NoticeType.STORAGE_FULL)

        assertEquals(Duration.ofMillis(videoMillis.getValue(format)), record.usage.apps["org.example.video"])
        assertEquals(Stored.Valid(record), test.open().usageFile().read())
        assertEquals(
            listOf(NoticeType.APP_NOT_BLOCKED, NoticeType.OPENED_WITH_PIN, NoticeType.STORAGE_FULL),
            NoticeLog(test.open()) { Instant.EPOCH }.notices.value.map { it.type },
        )
    }

    @Test
    fun `nothing of a published format is taken for damaged`() = formats.forEach { format ->
        val test = installed(format)
        val storage = test.open()
        StateStore(storage) { true }
        NoticeLog(storage) { Instant.EPOCH }
        storage.usageFile().read()
        storage.suspendedApps().read()
        CrashGuard(storage, 1, { 0 }, {}, {}).isLockReleased()

        assertEquals(format, emptyList<DamagedFile>(), storage.takeDamagedFiles())
    }

    @Test
    fun `fields that did not exist yet do not lose the rules`() {
        val test = TestStorage()
        test.damage("state.json", test.main, test.backup, content = "{\"isSetUp\":true,\"rules\":{\"apps\":{\"game\":\"BLOCKED\"}}}")

        val state = StateStore(test.open()) { true }.state.value

        assertFalse(state.areRulesLost)
        assertEquals(mapOf("game" to AppAccess.BLOCKED), state.rules.apps)
    }

    @Test
    fun `going back to an older Couto keeps the newer files as they were`() {
        val test = installed("52bf361")
        val changed = listOf("state.json", "pin.json", "recovery.json").associateWith { name ->
            JSONObject(File(test.main, name).readText()).put("version", 99).put("unknown", "field").toString()
        }
        changed.forEach { (name, content) -> test.damage(name, test.main, test.backup, content = content) }
        val storage = test.open()

        StateStore(storage) { true }.apply {
            assertFalse(state.value.areRulesLost)
            update { it.copy(lock = null) }
        }
        assertEquals(PinResult.Correct, test.vault().verify("482913"))

        changed.forEach { (name, content) ->
            listOf(test.main, test.backup).forEach { assertEquals(content, File(it, name).readText()) }
        }
    }

    @Test
    fun `newer rules that cannot be understood lock the phone and are not overwritten`() {
        val test = TestStorage()
        val content = "{\"version\":99,\"everything\":\"new\"}"
        test.damage("state.json", test.main, test.backup, content = content)

        val state = StateStore(test.open()) { false }.state.value

        assertTrue(state.isSetUp)
        assertEquals(RULES_LOST_LOCK_ID, state.lock?.id)
        listOf(test.main, test.backup).forEach { assertEquals(content, File(it, "state.json").readText()) }
    }
}
