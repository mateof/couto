package io.github.mateof.couto.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

sealed interface ReleaseStatus {
    data object None : ReleaseStatus
    data object Running : ReleaseStatus
    data class StillPaused(val apps: Set<String>) : ReleaseStatus
    data class Done(
        val pausedApps: Set<String> = emptySet(),
        val pausedByOthers: Set<String> = emptySet(),
        val failedSteps: Set<String> = emptySet(),
    ) : ReleaseStatus
}

class ReleaseReport(storage: Storage) {
    private val file = storage.file(
        name = "released.json",
        format = Format(ReleaseStatus::toJson, JSONObject::toReleaseStatus, migrations = listOf(::withStatus)),
    )
    private val saved = file.read().valueOrNull() ?: ReleaseStatus.None
    private val current = MutableStateFlow(saved.takeIf { it is ReleaseStatus.Done } ?: ReleaseStatus.None)

    val status: StateFlow<ReleaseStatus> = current.asStateFlow()

    val isRunning: Boolean
        get() = current.value == ReleaseStatus.Running

    var wasInterrupted = saved == ReleaseStatus.Running
        private set

    fun show(status: ReleaseStatus) {
        wasInterrupted = false
        current.value = status
        if (status is ReleaseStatus.Done || status == ReleaseStatus.Running) file.save(status) else file.delete()
    }

    fun recover(isDeviceOwner: () -> Boolean, pausedApps: () -> Set<String>, onStillManaged: () -> Unit, onReleased: () -> Unit) {
        if (!wasInterrupted) return
        val status = statusAfterInterruption(isDeviceOwner(), pausedApps)
        if (status == ReleaseStatus.None) onStillManaged() else onReleased()
        show(status)
    }

    fun canManage(isDeviceOwner: Boolean): Boolean = isDeviceOwner && !isRunning

    fun forgetDone() {
        if (current.value is ReleaseStatus.Done) show(ReleaseStatus.None)
    }
}

fun statusAfterInterruption(isDeviceOwner: Boolean, pausedApps: () -> Set<String>): ReleaseStatus =
    if (isDeviceOwner) ReleaseStatus.None else ReleaseStatus.Done(pausedApps())

private const val RUNNING = "running"
private const val DONE = "done"

private fun ReleaseStatus.toJson(): JSONObject {
    val done = this as? ReleaseStatus.Done ?: return JSONObject().put("status", RUNNING)
    return JSONObject()
        .put("status", DONE)
        .put("pausedApps", done.pausedApps.toJsonStrings())
        .put("pausedByOthers", done.pausedByOthers.toJsonStrings())
        .put("failedSteps", done.failedSteps.toJsonStrings())
}

private fun withStatus(json: JSONObject): JSONObject = json.put("status", DONE)

private fun JSONObject.toReleaseStatus(): ReleaseStatus = when (val status = getString("status")) {
    RUNNING -> ReleaseStatus.Running
    DONE -> ReleaseStatus.Done(strings("pausedApps"), strings("pausedByOthers"), strings("failedSteps"))
    else -> error("Unknown release status: $status")
}
