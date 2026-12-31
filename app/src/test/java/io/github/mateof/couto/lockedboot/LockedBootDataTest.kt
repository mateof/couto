package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.data.toJson
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Tracking
import java.io.File
import java.time.Duration
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedBootDataTest {
    private val main = TestStorage()
    private val copy = TestStorage()
    private val lostMode = LostMode("3c9", "Llama, por favor", "600 000 000")
    private val lost = LocalState(
        isSetUp = true,
        rules = RuleSet(appLimits = mapOf("org.example.video" to DailyLimit(30, 60)), totalLimit = DailyLimit(90, 120)),
        lock = LockOrder("lock-1"),
        ruleVersions = mapOf("rule-1" to 4L),
        tracking = Tracking("route-1", Duration.ofMinutes(1)),
        lostMode = lostMode,
        openedLostModes = setOf("1a1"),
        alarmVolumeBefore = 3,
    )

    private fun mainStore() = StateStore(main.open()) { true }

    private fun data() = LockedBootData(copy.open())

    private fun copiedFiles() = listOf(copy.main, copy.backup).flatMap { it.walk().filter(File::isFile) }

    private fun startLocked(ringingFrom: Int? = null) = data().also { data ->
        data.begin()
        data.store.update { it.copy(alarmVolumeBefore = it.alarmVolumeBefore ?: ringingFrom) }
    }

    @Test
    fun `the copy only has the lost mode and the volume before the alarm`() {
        data().keep(lost)

        val copied = JSONObject(File(copy.main, "state.json").readText()).apply { remove("version") }
        val allowed = LocalState(lostMode = lostMode, alarmVolumeBefore = 3).toJson()
        assertEquals(allowed.toString(), JSONObject(copied.toString()).toString())
        copiedFiles().forEach { file ->
            listOf("org.example.video", "lock-1", "rule-1", "route-1", "1a1").forEach { assertFalse("$it in $file", it in file.readText()) }
        }
    }

    @Test
    fun `the message and the phone do not stay in the open storage when the lost mode ends`() {
        val data = data()
        data.keep(lost)
        copy.damage("state.json.damaged", copy.main, content = "Llama, por favor")

        data.keep(lost.copy(lostMode = null, alarmVolumeBefore = null))

        assertEquals(emptyList<File>(), copiedFiles())
        assertNull(data().store.state.value.lostMode)
    }

    @Test
    fun `releasing the phone leaves nothing in the open storage`() {
        val data = data()
        data.keep(lost)
        data.begin()

        data.forget()

        assertEquals(emptyList<File>(), copiedFiles())
    }

    @Test
    fun `forgetting everything empties the usual storage and the open one`() {
        val storage = main.open()
        val store = StateStore(storage) { false }.apply { update { lost } }
        val data = data()
        data.keep(lost)
        data.begin()

        forgetStates(store, storage, data)

        assertEquals(LocalState(), store.state.value)
        assertEquals(emptyList<File>(), copiedFiles())
        assertEquals(emptyList<File>(), listOf(main.main, main.backup).flatMap { it.walk().filter(File::isFile) })
    }

    @Test
    fun `a lost mode opened with the PIN does not come back from an old copy and a new one is copied`() {
        data().keep(lost)
        val store = mainStore().apply { update { lost.copy(alarmVolumeBefore = null).openingLostMode("3c9") } }
        startLocked()

        val data = data()
        data.giveBackTo(store)
        assertNull(store.state.value.lostMode)
        assertEquals(setOf("1a1", "3c9"), store.state.value.openedLostModes)

        store.update { it.copy(lostMode = LostMode("7f2")) }
        data.keep(store.state.value)
        assertEquals(LostMode("7f2"), data().store.state.value.lostMode)
    }

    @Test
    fun `after ringing before the unlock only the volume to give back changes in the state`() {
        val before = lost.copy(alarmVolumeBefore = null)
        val store = mainStore().apply { update { before } }
        data().keep(before)
        startLocked(ringingFrom = 5)

        data().giveBackTo(store)

        assertEquals(before.copy(alarmVolumeBefore = 5), store.state.value)
        assertEquals(before.copy(alarmVolumeBefore = 5), mainStore().state.value)
    }

    @Test
    fun `without ringing before the unlock the saved state does not change by a single byte`() {
        val store = mainStore().apply { update { lost } }
        val saved = File(main.main, "state.json").readText()
        data().keep(lost)
        startLocked(ringingFrom = 7)

        data().giveBackTo(store)

        assertEquals(saved, File(main.main, "state.json").readText())
        assertEquals(lost, mainStore().state.value)
    }

    @Test
    fun `the volume that the state already had wins over the one of an old copy`() {
        val store = mainStore().apply { update { lost } }
        data().keep(lost.copy(alarmVolumeBefore = null))
        startLocked(ringingFrom = 7)

        data().giveBackTo(store)

        assertEquals(lost, mainStore().state.value)
    }

    @Test
    fun `the volume of a boot that was not locked is not given back again`() {
        data().keep(lost)
        val store = mainStore().apply { update { lost.copy(alarmVolumeBefore = null) } }

        data().giveBackTo(store)

        assertNull(store.state.value.alarmVolumeBefore)
    }

    @Test
    fun `cut before saving the state, the next start gives the volume back`() {
        val before = lost.copy(alarmVolumeBefore = null)
        mainStore().update { before }
        data().keep(before)
        startLocked(ringingFrom = 5)
        val store = mainStore()
        main.disk.isReadOnly = true

        data().giveBackTo(store)
        assertNull(mainStore().state.value.alarmVolumeBefore)

        main.disk.isReadOnly = false
        val next = mainStore()
        data().giveBackTo(next)
        assertEquals(before.copy(alarmVolumeBefore = 5), mainStore().state.value)
    }

    @Test
    fun `cut before forgetting the locked boot, repeating it gives the same state`() {
        val before = lost.copy(alarmVolumeBefore = null)
        val store = mainStore().apply { update { before } }
        data().keep(before)
        startLocked(ringingFrom = 5)
        val mark = File(copy.main, "locked-boot.json").readText()
        data().giveBackTo(store)
        assertFalse(File(copy.main, "locked-boot.json").exists())
        File(copy.main, "locked-boot.json").writeText(mark)

        val next = mainStore()
        data().giveBackTo(next)

        assertEquals(before.copy(alarmVolumeBefore = 5), next.state.value)
        assertFalse(File(copy.main, "locked-boot.json").exists())
    }

    @Test
    fun `a damaged copy is ignored and the rules stay`() {
        val store = mainStore().apply { update { lost } }
        data().keep(lost)
        data().begin()
        copy.damage("state.json", copy.main, copy.backup)

        val data = data()
        assertNull(data.store.state.value.lostMode)
        data.giveBackTo(store)

        assertEquals(lost, mainStore().state.value)
    }

    @Test
    fun `a copy that did not fit is saved when there is room`() {
        val data = data()
        copy.disk.isFull = true
        data.keep(lost)
        copy.disk.isFull = false
        assertNull(data().store.state.value.lostMode)

        data.saveUnsaved()

        assertEquals(lostMode, data().store.state.value.lostMode)
        assertTrue(File(copy.main, "state.json").exists())
    }
}
