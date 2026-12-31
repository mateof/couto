package io.github.mateof.couto.policy

private const val RESUME_ATTEMPTS = 3

class ReleaseStep(val name: String, val run: () -> Unit)

fun lockReleaseSteps(
    stopAlarm: () -> Unit,
    stopLocation: () -> Unit,
    clearLockScreenMessage: () -> Unit,
    deactivateScreenLock: () -> Unit,
    releaseLauncher: () -> Unit,
) = listOf(
    ReleaseStep("alarm", stopAlarm),
    ReleaseStep("location", stopLocation),
    ReleaseStep("lock_screen_message", clearLockScreenMessage),
    ReleaseStep("screen_lock", deactivateScreenLock),
    ReleaseStep("launcher", releaseLauncher),
)

sealed interface ReleaseResult {
    data class StillPaused(val apps: Set<String>) : ReleaseResult
    data class Released(
        val pausedApps: Set<String>,
        val pausedByOthers: Set<String>,
        val failedSteps: List<String>,
    ) : ReleaseResult
}

class DeviceRelease(
    private val suspender: AppSuspender,
    private val suspendedByCouto: () -> Set<String>,
    private val steps: () -> List<ReleaseStep>,
    private val clearDeviceOwner: () -> Unit,
    private val onFailure: (String, Throwable) -> Unit,
) {
    fun run(leavePausedApps: Boolean): ReleaseResult {
        val (pausedApps, pausedByOthers) = resumeApps()
        if (pausedApps.isNotEmpty() && !leavePausedApps) return ReleaseResult.StillPaused(pausedApps)
        val failedSteps = (steps() + ReleaseStep("device_owner", clearDeviceOwner)).mapNotNull(::runOrReport)
        return ReleaseResult.Released(pausedApps, pausedByOthers, failedSteps)
    }

    private fun resumeApps(): PausedApps {
        val ours = suspendedByCouto()
        val suspended = suspender.suspended() + ours.filter(suspender::isSuspended)
        var refused = suspended
        repeat(RESUME_ATTEMPTS) {
            refused = refused.filterNot(::canResume).filter(suspender::isSuspended).toSet()
        }
        return PausedApps(refused, byOthers = (ours - refused).filter(suspender::isSuspended).toSet())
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

    private data class PausedApps(val refused: Set<String>, val byOthers: Set<String>)
}
