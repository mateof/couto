package io.github.mateof.couto.lock

import android.app.ActivityOptions
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.util.Log
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.policy.EssentialPackages

const val LOCK_FEATURES =
    DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or
        DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
        DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD or
        DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
        DevicePolicyManager.LOCK_TASK_FEATURE_BLOCK_ACTIVITY_START_IN_TASK

interface LockScreenControl {
    val isActive: Boolean

    fun isLockedWith(allowedApps: Set<String>): Boolean

    fun activate(allowedApps: Set<String>)

    fun deactivate()
}

class ScreenLock(private val context: Context) : LockScreenControl {
    private val owner = DeviceOwner(context)
    private val lockActivity = ComponentName(context, LockActivity::class.java)

    override val isActive: Boolean
        get() = owner.policies.isLockTaskPermitted(context.packageName)

    private val isLockActivityEnabled: Boolean
        get() = context.packageManager.getComponentEnabledSetting(lockActivity) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    override fun isLockedWith(allowedApps: Set<String>): Boolean =
        isActive && isLockActivityEnabled && owner.policies.getLockTaskPackages(owner.admin).toSet() == packagesFor(allowedApps)

    override fun activate(allowedApps: Set<String>) {
        val wasActive = isActive && isLockActivityEnabled
        owner.policies.setLockTaskPackages(owner.admin, packagesFor(allowedApps).toTypedArray())
        if (wasActive) return
        owner.policies.setLockTaskFeatures(owner.admin, LOCK_FEATURES)
        setLockActivityState(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        owner.policies.addPersistentPreferredActivity(owner.admin, homeFilter(), lockActivity)
        show()
    }

    fun show() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle()
        try {
            context.startActivity(home, options)
        } catch (error: SecurityException) {
            Log.e("CoutoLock", "Another launcher answered instead of the lock screen", error)
            context.startActivity(Intent(home).setComponent(lockActivity), options)
        }
    }

    override fun deactivate() {
        LockActivity.leavingLockTask {
            owner.policies.clearPackagePersistentPreferredActivities(owner.admin, context.packageName)
            owner.policies.setLockTaskPackages(owner.admin, emptyArray())
            setLockActivityState(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        }
    }

    fun forgetHalfSavedLock() {
        if (owner.isActive) deactivate() else setLockActivityState(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
    }

    private fun packagesFor(allowedApps: Set<String>): Set<String> =
        EssentialPackages(context).run { callPackages() + systemDialogs() } + allowedApps + context.packageName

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
