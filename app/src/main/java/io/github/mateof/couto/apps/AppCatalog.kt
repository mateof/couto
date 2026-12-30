package io.github.mateof.couto.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.mateof.couto.engine.VisibleActivity
import io.github.mateof.couto.policy.EssentialPackages
import io.github.mateof.couto.policy.HomeRole

class AppCatalog(private val context: Context) {
    private val packageManager = context.packageManager
    private val essentialPackages = EssentialPackages(context)
    private val homeRole = HomeRole(context)

    @Volatile
    var essential: Set<String> = emptySet()
        private set

    @Volatile
    var controllable: Set<String> = emptySet()
        private set

    @Volatile
    var dialers: Set<String> = emptySet()
        private set

    @Volatile
    var emergencyDialers: Set<String> = emptySet()
        private set

    fun refresh() {
        essentialPackages.callApps().let {
            dialers = it.dialers
            emergencyDialers = it.emergency
        }
        essential = essentialPackages.resolve()
        controllable = (withIcon() + installedByUser()) - essential
    }

    fun homes(): Set<VisibleActivity> = homeRole.homes()

    fun label(app: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(app, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        app
    }

    fun icon(app: String): Drawable = try {
        packageManager.getApplicationIcon(app)
    } catch (_: PackageManager.NameNotFoundException) {
        packageManager.defaultActivityIcon
    }

    fun countInstalled(): Int = (withIcon() + installedByUser() - context.packageName).size

    fun open(app: String) {
        packageManager.getLaunchIntentForPackage(app)?.let(context::startActivity)
    }

    private fun withIcon(): Set<String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toSet()
    }

    private fun installedByUser(): Set<String> =
        packageManager.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .map { it.packageName }
            .toSet()
}
