package io.github.mateof.couto.policy

import android.content.Context
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.monitor.MonitorService

sealed interface ReleaseResult {
    data object Released : ReleaseResult
    data class StillSuspended(val packages: Set<String>) : ReleaseResult
}

class DeviceRelease(private val context: Context) {
    private val owner = DeviceOwner(context)

    fun run(): ReleaseResult {
        ScreenLock(context).deactivate()

        val stillSuspended = PackageSuspender(context).resumeAll()
        if (stillSuspended.isNotEmpty()) return ReleaseResult.StillSuspended(stillSuspended)

        BaseRestrictions(context).clear()
        MonitorService.stop(context)
        clearDeviceOwner()
        return ReleaseResult.Released
    }

    @Suppress("DEPRECATION")
    private fun clearDeviceOwner() {
        owner.policies.clearDeviceOwnerApp(owner.admin.packageName)
    }
}
