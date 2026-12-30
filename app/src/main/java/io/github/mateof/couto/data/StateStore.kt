package io.github.mateof.couto.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class StateStore(context: Context) {
    private val file = JsonFile(context, "state.json")
    private val current = MutableStateFlow(file.read()?.toLocalState() ?: LocalState())

    val state: StateFlow<LocalState> = current.asStateFlow()

    @Synchronized
    fun update(change: (LocalState) -> LocalState) {
        val changed = change(current.value)
        if (changed == current.value) return
        file.write(changed.toJson())
        current.value = changed
    }

    @Synchronized
    fun clear() {
        file.delete()
        current.value = LocalState()
    }
}
