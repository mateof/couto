package io.github.mateof.couto.data

import io.github.mateof.couto.engine.LockOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

const val RULES_LOST_LOCK_ID = "rules-lost"

class StateStore(storage: Storage, private val wasSetUp: () -> Boolean) {
    private val file = storage.file("state.json", LocalState::toJson, JSONObject::toLocalState, hasBackup = true)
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
        val saved = file.read().valueOrNull()
        if (saved?.isSetUp == true || !wasSetUp()) return saved ?: LocalState()
        return LocalState(isSetUp = true, lock = LockOrder(RULES_LOST_LOCK_ID), areRulesLost = true).also(file::save)
    }
}
