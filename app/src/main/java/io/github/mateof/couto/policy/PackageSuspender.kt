package io.github.mateof.couto.policy

import android.content.Context
import android.content.pm.PackageManager
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.engine.planSuspension

class PackageSuspender(context: Context) {
    private val owner = DeviceOwner(context)
    private val packageManager = context.packageManager
    private val essentials = EssentialPackages(context)

    fun suspend(packages: Set<String>): Set<String> {
        val plan = planSuspension(packages, essentials.resolve())
        return plan.protectedPackages + setSuspended(plan.packages, true)
    }

    fun resume(packages: Set<String>): Set<String> = setSuspended(packages, false)

    fun resumeAll(): Set<String> {
        val suspended = packageManager
            .getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.packageName }
            .filter { packageManager.isPackageSuspended(it) }
            .toSet()
        return resume(suspended)
    }

    private fun setSuspended(packages: Set<String>, suspended: Boolean): Set<String> =
        owner.policies
            .setPackagesSuspended(owner.admin, packages.toTypedArray(), suspended)
            .toSet()
}
