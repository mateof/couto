package io.github.mateof.couto.policy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import io.github.mateof.couto.admin.DeviceOwner

data class RoleHolders(val active: String?, val system: Set<String>, val canChange: Boolean = true) {
    val essential: Set<String>
        get() = if (system.isEmpty() || !canChange) system + setOfNotNull(active) else system
}

interface RoleFallback {
    fun moveAwayFrom(blocked: Set<String>, isScreenLocked: Boolean)
}

class DeviceRoles(private val context: Context) : RoleFallback {
    private val packageManager = context.packageManager
    private val owner = DeviceOwner(context)
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val inputMethods = context.getSystemService(InputMethodManager::class.java)
    private var forcedLauncher: ComponentName? = null
    private var isForcedLauncherKnown = false

    fun keyboard() = RoleHolders(
        active = activeKeyboard(),
        system = systemKeyboards().map { it.packageName }.toSet(),
    )

    fun dialer() = RoleHolders(
        active = telecom?.defaultDialerPackage,
        system = setOfNotNull(telecom?.systemDialerPackage),
        canChange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    )

    fun launcher() = RoleHolders(
        active = packageManager.resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName,
        system = systemLaunchers().map { it.activityInfo.packageName }.toSet(),
    )

    override fun moveAwayFrom(blocked: Set<String>, isScreenLocked: Boolean) {
        moveKeyboard(blocked)
        moveDialer(blocked)
        moveLauncher(blocked, isScreenLocked)
    }

    fun releaseLauncher() {
        systemLaunchers().forEach {
            owner.policies.clearPackagePersistentPreferredActivities(owner.admin, it.activityInfo.packageName)
        }
        forcedLauncher = null
    }

    private fun moveKeyboard(blocked: Set<String>) {
        if (activeKeyboard() !in blocked) return
        systemKeyboards().firstOrNull()?.let {
            owner.policies.setSecureSetting(owner.admin, Settings.Secure.DEFAULT_INPUT_METHOD, it.id)
        }
    }

    private fun moveDialer(blocked: Set<String>) {
        val dialer = dialer()
        if (dialer.active !in blocked || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        dialer.system.firstOrNull()?.let(owner.policies::setDefaultDialerApplication)
    }

    private fun moveLauncher(blocked: Set<String>, isScreenLocked: Boolean) {
        val wanted = if (isScreenLocked || blocked.none(installedLaunchers()::contains)) null else preferredSystemLauncher()
        if (isForcedLauncherKnown && wanted == forcedLauncher) return
        releaseLauncher()
        if (wanted != null) owner.policies.addPersistentPreferredActivity(owner.admin, homeFilter(), wanted)
        forcedLauncher = wanted
        isForcedLauncherKnown = true
    }

    private fun installedLaunchers(): Set<String> =
        packageManager.queryIntentActivities(home(), 0).map { it.activityInfo.packageName }.toSet()

    private fun preferredSystemLauncher(): ComponentName? =
        systemLaunchers().maxByOrNull { it.priority }?.activityInfo?.let { ComponentName(it.packageName, it.name) }

    private fun systemLaunchers(): List<ResolveInfo> =
        packageManager.queryIntentActivities(home(), PackageManager.MATCH_SYSTEM_ONLY)
            .filter { it.priority >= 0 && it.activityInfo.packageName != context.packageName }

    private fun systemKeyboards() = inputMethods.enabledInputMethodList.filter { isSystem(it.packageName) }

    private fun activeKeyboard(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)
            ?.packageName

    private fun isSystem(app: String): Boolean = try {
        packageManager.getApplicationInfo(app, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun home() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        addCategory(Intent.CATEGORY_DEFAULT)
    }
}
