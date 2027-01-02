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
    val hasRemains: Boolean

    fun isLockedWith(allowedApps: Set<String>): Boolean

    fun activate(allowedApps: Set<String>)

    fun deactivate()
}

class ScreenLock(private val context: Context) : LockScreenControl {
    private val owner = DeviceOwner(context)
    private val lockActivity = ComponentName(context, LockActivity::class.java)
    private val switch = LockSwitch(Pieces())

    override val isActive: Boolean
        get() = owner.policies.isLockTaskPermitted(context.packageName)

    override val hasRemains: Boolean
        get() = switch.hasRemains

    override fun isLockedWith(allowedApps: Set<String>): Boolean = switch.isOnWith(packagesFor(allowedApps))

    override fun activate(allowedApps: Set<String>) = switch.turnOn(packagesFor(allowedApps))

    override fun deactivate() = switch.turnOff()

    fun clearRemains() = orLog("The remains of the lock could not be removed", switch::clearRemains)

    fun showIfComplete() = orLog("The lock screen could not be opened", switch::openIfComplete)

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

    private fun orLog(message: String, step: () -> Unit) = try {
        step()
    } catch (error: RuntimeException) {
        Log.e("CoutoLock", message, error)
        Unit
    }

    private fun packagesFor(allowedApps: Set<String>): Set<String> =
        EssentialPackages(context).run { callPackages() + systemDialogs() } + allowedApps + context.packageName

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        addCategory(Intent.CATEGORY_DEFAULT)
    }

    private inner class Pieces : LockPieces {
        override val isPermitted: Boolean
            get() = isActive

        override val isScreenEnabled: Boolean
            get() = context.packageManager.getComponentEnabledSetting(lockActivity) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        override val isOwner: Boolean
            get() = owner.isActive

        override fun allowed(): Set<String> = owner.policies.getLockTaskPackages(owner.admin).toSet()

        override fun allow(packages: Set<String>) = owner.policies.setLockTaskPackages(owner.admin, packages.toTypedArray())

        override fun setFeatures() = owner.policies.setLockTaskFeatures(owner.admin, LOCK_FEATURES)

        override fun pinHome() = owner.policies.addPersistentPreferredActivity(owner.admin, homeFilter(), lockActivity)

        override fun unpinHome() = owner.policies.clearPackagePersistentPreferredActivities(owner.admin, context.packageName)

        override fun enableScreen(isEnabled: Boolean) = context.packageManager.setComponentEnabledSetting(
            lockActivity,
            if (isEnabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )

        override fun leaving(change: () -> Unit) = LockActivity.leavingLockTask(change)

        override fun open() = show()
    }
}
