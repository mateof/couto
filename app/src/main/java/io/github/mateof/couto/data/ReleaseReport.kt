package io.github.mateof.couto.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

sealed interface ReleaseStatus {
    data object None : ReleaseStatus
    data object Running : ReleaseStatus
    data class StillPaused(val apps: Set<String>) : ReleaseStatus
    data class Done(val pausedApps: Set<String>, val failedSteps: Set<String>) : ReleaseStatus
}

class ReleaseReport(storage: Storage) {
    private val file = storage.file("released.json", ReleaseStatus.Done::toJson, JSONObject::toReleaseDone)
    private val current = MutableStateFlow<ReleaseStatus>(file.read().valueOrNull() ?: ReleaseStatus.None)

    val status: StateFlow<ReleaseStatus> = current.asStateFlow()

    fun show(status: ReleaseStatus) {
        current.value = status
        if (status is ReleaseStatus.Done) file.save(status) else file.delete()
    }

    fun forgetDone() {
        if (current.value is ReleaseStatus.Done) show(ReleaseStatus.None)
    }
}

private fun ReleaseStatus.Done.toJson() = JSONObject()
    .put("pausedApps", pausedApps.toJsonStrings())
    .put("failedSteps", failedSteps.toJsonStrings())

private fun JSONObject.toReleaseDone() = ReleaseStatus.Done(strings("pausedApps"), strings("failedSteps"))
