package io.github.mateof.couto.policy

import android.content.Context
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.monitor.WatchdogJob

class DeviceRelease(private val context: Context) {
    private val owner = DeviceOwner(context)
    private val suspender = PackageSuspender(context)

    fun run(): List<String> = runEveryStep(
        steps(),
        onFailure = { step, error -> Log.e("CoutoRelease", "Could not undo $step", error) },
    )

    private fun steps(): List<ReleaseStep> =
        listOf(
            ReleaseStep("monitor") { MonitorService.stop(context) },
            ReleaseStep("watchdog") { WatchdogJob.cancel(context) },
            ReleaseStep("screen_lock") { ScreenLock(context).deactivate() },
        ) +
            suspender.suspended().map { app -> ReleaseStep(app) { resume(app) } } +
            BaseRestrictions(context).releaseSteps() +
            ReleaseStep("device_owner", ::clearDeviceOwner)

    private fun resume(app: String) {
        check(suspender.setSuspended(setOf(app), false).isEmpty()) { "$app is still suspended" }
    }

    @Suppress("DEPRECATION")
    private fun clearDeviceOwner() {
        owner.policies.clearDeviceOwnerApp(owner.admin.packageName)
    }
}
