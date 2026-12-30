package io.github.mateof.couto.policy

import android.content.Context
import android.content.pm.PackageManager
import io.github.mateof.couto.admin.DeviceOwner

interface AppSuspender {
    fun suspended(): Set<String>

    fun isSuspended(app: String): Boolean

    fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String>
}

class PackageSuspender(context: Context) : AppSuspender {
    private val owner = DeviceOwner(context)
    private val packageManager = context.packageManager

    override fun suspended(): Set<String> =
        packageManager
            .getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.packageName }
            .filter(::isSuspended)
            .toSet()

    override fun isSuspended(app: String): Boolean = try {
        packageManager.isPackageSuspended(app)
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> {
        if (apps.isEmpty()) return emptySet()
        return owner.policies
            .setPackagesSuspended(owner.admin, apps.toTypedArray(), isSuspended)
            .toSet()
    }
}
