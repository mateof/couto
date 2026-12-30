package io.github.mateof.couto.policy

import android.content.Context
import android.os.UserManager
import io.github.mateof.couto.admin.DeviceOwner

class BaseRestrictions(context: Context) {
    private val owner = DeviceOwner(context)

    fun apply() {
        owner.policies.setUninstallBlocked(owner.admin, owner.admin.packageName, true)
        restrictions.forEach { owner.policies.addUserRestriction(owner.admin, it) }
    }

    fun clear() {
        val applied = owner.policies.getUserRestrictions(owner.admin)
        applied.keySet().forEach { owner.policies.clearUserRestriction(owner.admin, it) }
        owner.policies.setUninstallBlocked(owner.admin, owner.admin.packageName, false)
    }

    private companion object {
        val restrictions = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY,
        )
    }
}
