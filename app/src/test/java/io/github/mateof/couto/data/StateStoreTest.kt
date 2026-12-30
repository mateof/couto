package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LiftedLimits
import io.github.mateof.couto.engine.LiftedWindow
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.NewApps
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.TimeGrant
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StateStoreTest {
    private val test = TestStorage()
    private val day = LocalDate.of(2026, 3, 10)
    private val moment = Instant.parse("2026-03-10T17:00:00Z")
    private val fullState = LocalState(
        isSetUp = true,
        rules = RuleSet(
            apps = mapOf("chat" to AppAccess.ALWAYS, "game" to AppAccess.BLOCKED),
            appLimits = mapOf("video" to DailyLimit(30, null)),
            totalLimit = DailyLimit(60, 120),
            schedules = listOf(
                Schedule(
                    "night", "Dormir \"ben\"", ScheduleKind.SCHOOL, setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY),
                    LocalTime.of(22, 0), LocalTime.of(7, 30), setOf("chat"),
                ),
            ),
            newApps = NewApps.ALLOW,
        ),
        lock = LockOrder("one", moment),
        lockedHereAt = moment,
        panelOrder = PanelOrder("one", isActive = true, until = moment, askedAt = moment),
        unlock = AdminUnlock(
            pausedUntil = moment,
            pausedLockId = "one",
            areRulesPaused = true,
            liftedLocks = setOf("zero", "one"),
            liftedWindows = setOf(LiftedWindow("night", moment)),
            liftedLimits = LiftedLimits(day, Duration.ofMinutes(60), mapOf("video" to Duration.ofMinutes(30))),
        ),
        extra = ExtraTime(day, Duration.ofMinutes(15), mapOf("video" to Duration.ofMinutes(5))),
        grants = listOf(
            TimeGrant("s1", moment, null, Duration.ofMinutes(15)),
            TimeGrant("s2", moment, "video", Duration.ofMinutes(5)),
        ),
        inventory = AppInventory(setOf("chat", "game"), setOf("video")),
        areRulesLost = true,
    )

    private fun store(wasSetUp: Boolean = true) = StateStore(test.open()) { wasSetUp }

    @Test
    fun `every field of the state survives being saved and read`() {
        assertEquals(fullState, JSONObject(fullState.toJson().toString()).toLocalState())
        assertEquals(LocalState(), JSONObject(LocalState().toJson().toString()).toLocalState())
    }

    @Test
    fun `with one damaged copy the rules are kept`() {
        store().update { fullState }
        test.damage("state.json", test.main)

        assertEquals(fullState, store().state.value)
    }

    @Test
    fun `an unknown value in both copies locks the phone and never goes back to the setup`() {
        store().update { fullState }
        val unknown = fullState.toJson().toString().replace("\"BLOCKED\"", "\"FORBIDDEN\"")
        test.damage("state.json", test.main, test.backup, content = unknown)

        repeat(2) {
            val state = store().state.value
            assertTrue(state.isSetUp)
            assertTrue(state.areRulesLost)
            assertEquals(RULES_LOST_LOCK_ID, state.lock?.id)
        }
    }

    @Test
    fun `with both copies deleted a phone already set up is locked too`() {
        assertTrue(store(wasSetUp = true).state.value.isSetUp)
    }

    @Test
    fun `a phone that was never set up starts the setup`() {
        assertEquals(LocalState(), store(wasSetUp = false).state.value)
    }

    @Test
    fun `after losing the rules the installed apps are not treated as new`() {
        val lost = LocalState(isSetUp = true, areRulesLost = true)

        assertEquals(AppInventory(known = setOf("video")), lost.inventoryOver(setOf("video")))
        assertEquals(AppInventory(), LocalState(isSetUp = true).inventoryOver(setOf("video")))
    }

    @Test
    fun `with a full disk a new lock applies although it is not saved`() {
        val store = store()
        test.disk.isFull = true

        assertFalse(store.update { fullState })
        assertEquals(fullState, store.state.value)
    }
}
