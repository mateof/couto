package io.github.mateof.couto.policy

import android.content.Context
import android.content.pm.PackageManager
import io.github.mateof.couto.admin.DeviceOwner

class PackageSuspender(context: Context) {
    private val owner = DeviceOwner(context)
    private val packageManager = context.packageManager

    fun suspended(): Set<String> =
        packageManager
            .getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.packageName }
            .filter(packageManager::isPackageSuspended)
            .toSet()

    fun setSuspended(packages: Set<String>, suspended: Boolean): Set<String> {
        if (packages.isEmpty()) return emptySet()
        return owner.policies
            .setPackagesSuspended(owner.admin, packages.toTypedArray(), suspended)
            .toSet()
    }
}
