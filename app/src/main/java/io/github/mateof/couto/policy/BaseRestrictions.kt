package io.github.mateof.couto.policy

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.UserManager
import io.github.mateof.couto.R
import io.github.mateof.couto.admin.DeviceOwner

class BaseRestrictions(private val context: Context) {
    private val owner = DeviceOwner(context)
    private val policies = owner.policies
    private val admin = owner.admin

    fun areApplied(): Boolean =
        owner.isActive && policies.getUserRestrictions(admin).getBoolean(UserManager.DISALLOW_FACTORY_RESET)

    fun apply() {
        restrictions().forEach { policies.addUserRestriction(admin, it) }
        policies.setUninstallBlocked(admin, admin.packageName, true)
        policies.setUserControlDisabledPackages(admin, listOf(admin.packageName))
        policies.setAutoTimeEnabled(admin, true)
        policies.setAutoTimeZoneEnabled(admin, true)
        policies.setShortSupportMessage(admin, context.getString(R.string.support_message))
    }

    fun releaseSteps(): List<ReleaseStep> =
        policies.getUserRestrictions(admin).keySet().map { restriction ->
            ReleaseStep(restriction) { policies.clearUserRestriction(admin, restriction) }
        } + listOf(
            ReleaseStep("uninstall_blocked") { policies.setUninstallBlocked(admin, admin.packageName, false) },
            ReleaseStep("user_control") { policies.setUserControlDisabledPackages(admin, emptyList()) },
            ReleaseStep("support_message") { policies.setShortSupportMessage(admin, null) },
        )

    private fun restrictions(): List<String> =
        if (isDebugBuild()) alwaysRestricted else alwaysRestricted + UserManager.DISALLOW_DEBUGGING_FEATURES

    private fun isDebugBuild() = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private companion object {
        val alwaysRestricted = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY,
            UserManager.DISALLOW_CREATE_WINDOWS,
        )
    }
}
