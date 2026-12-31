package io.github.mateof.couto.data

import io.github.mateof.couto.engine.LockOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

const val RULES_LOST_LOCK_ID = "rules-lost"

class StateStore(storage: Storage, private val wasSetUp: () -> Boolean) {
    private val file = storage.file(
        name = "state.json",
        format = Format(LocalState::toJson, JSONObject::toLocalState, migrations = listOf(::withoutPanel, ::withoutReports, ::withoutLocation, ::withLocationNotSeen, ::withoutLostMode)),
        hasBackup = true,
    )
    private val current = MutableStateFlow(load())

    val state: StateFlow<LocalState> = current.asStateFlow()

    @Synchronized
    fun update(change: (LocalState) -> LocalState): Boolean {
        val changed = change(current.value)
        if (changed == current.value) return true
        current.value = changed
        return file.save(changed)
    }

    @Synchronized
    fun clear() {
        file.delete()
        current.value = LocalState()
    }

    private fun load(): LocalState {
        val stored = file.read()
        val saved = stored.valueOrNull()
        if (saved?.isSetUp == true) return saved
        if (stored !is Stored.Newer && !wasSetUp()) return saved ?: LocalState()
        return LocalState(isSetUp = true, lock = LockOrder(RULES_LOST_LOCK_ID), areRulesLost = true).also(file::save)
    }
}

private fun withoutPanel(state: JSONObject): JSONObject = state.put("grants", JSONArray())

private fun withoutReports(state: JSONObject): JSONObject =
    state.put("ruleVersions", JSONObject()).put("requests", JSONArray())

private fun withoutLocation(state: JSONObject): JSONObject = state.put("isLocationBorrowed", false)

private fun withLocationNotSeen(state: JSONObject): JSONObject = state

private fun withoutLostMode(state: JSONObject): JSONObject = state.put("openedLostModes", JSONArray())
