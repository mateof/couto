package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.Storage
import org.json.JSONObject

class LockedBootData(private val storage: Storage) {
    private val hadLockedBoot = storage.file("locked-boot.json", Format<Boolean>(encode = { JSONObject() }, decode = { true }))

    val store = StateStore(storage) { false }

    fun keep(state: LocalState) {
        val kept = state.keptForLockedBoot()
        if (kept == LocalState()) forget() else store.update { kept }
    }

    fun begin() {
        hadLockedBoot.save(true)
    }

    fun giveBackTo(main: StateStore) {
        if (!hadLockedBoot.exists) return
        val volume = store.state.value.alarmVolumeBefore
        if (main.update { it.copy(alarmVolumeBefore = it.alarmVolumeBefore ?: volume) }) hadLockedBoot.delete()
    }

    fun saveUnsaved() {
        if (storage.hasUnsavedChanges.value) storage.saveUnsaved()
    }

    fun forget() {
        store.clear()
        storage.clear()
    }
}

fun LocalState.keptForLockedBoot() = LocalState(lostMode = lostMode, alarmVolumeBefore = alarmVolumeBefore)

fun forgetStates(store: StateStore, storage: Storage, lockedBoot: LockedBootData) {
    store.clear()
    storage.clear()
    lockedBoot.forget()
}
