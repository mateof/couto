package io.github.mateof.couto.lock

import android.app.ActivityOptions
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.policy.EssentialPackages

class ScreenLock(private val context: Context) {
    private val owner = DeviceOwner(context)
    private val lockActivity = ComponentName(context, LockActivity::class.java)

    val isActive: Boolean
        get() = owner.policies.isLockTaskPermitted(context.packageName)

    fun activate() {
        val allowed = EssentialPackages(context).callPackages() + context.packageName
        owner.policies.setLockTaskPackages(owner.admin, allowed.toTypedArray())
        owner.policies.setLockTaskFeatures(
            owner.admin,
            DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS,
        )
        setLockActivityState(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        owner.policies.addPersistentPreferredActivity(owner.admin, homeFilter(), lockActivity)
        show()
    }

    fun show() {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle(),
        )
    }

    fun deactivate() {
        owner.policies.clearPackagePersistentPreferredActivities(owner.admin, context.packageName)
        setLockActivityState(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        owner.policies.setLockTaskPackages(owner.admin, emptyArray())
    }

    private fun setLockActivityState(state: Int) {
        context.packageManager.setComponentEnabledSetting(
            lockActivity,
            state,
            PackageManager.DONT_KILL_APP,
        )
    }

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        addCategory(Intent.CATEGORY_DEFAULT)
    }
}
