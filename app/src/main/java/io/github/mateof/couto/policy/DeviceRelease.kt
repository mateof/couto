package io.github.mateof.couto.policy

private const val RESUME_ATTEMPTS = 3

class ReleaseStep(val name: String, val run: () -> Unit)

sealed interface ReleaseResult {
    data class StillPaused(val apps: Set<String>) : ReleaseResult
    data class Released(val pausedApps: Set<String>, val failedSteps: List<String>) : ReleaseResult
}

class DeviceRelease(
    private val suspender: AppSuspender,
    private val suspendedByCouto: () -> Set<String>,
    private val steps: () -> List<ReleaseStep>,
    private val clearDeviceOwner: () -> Unit,
    private val onFailure: (String, Throwable) -> Unit,
) {
    fun run(leavePausedApps: Boolean): ReleaseResult {
        val pausedApps = resumeApps()
        if (pausedApps.isNotEmpty() && !leavePausedApps) return ReleaseResult.StillPaused(pausedApps)
        val failedSteps = (steps() + ReleaseStep("device_owner", clearDeviceOwner)).mapNotNull(::runOrReport)
        return ReleaseResult.Released(pausedApps, failedSteps)
    }

    private fun resumeApps(): Set<String> {
        val ours = suspendedByCouto()
        var pending = suspender.suspended()
        repeat(RESUME_ATTEMPTS) {
            val refused = pending.filterNot(::canResume).toSet()
            pending = pending.filter { suspender.isSuspended(it) && (it in ours || it in refused) }.toSet()
        }
        return pending
    }

    private fun canResume(app: String): Boolean = try {
        suspender.setSuspended(setOf(app), false).isEmpty()
    } catch (error: RuntimeException) {
        onFailure(app, error)
        false
    }

    private fun runOrReport(step: ReleaseStep): String? = try {
        step.run()
        null
    } catch (error: RuntimeException) {
        onFailure(step.name, error)
        step.name
    }
}
