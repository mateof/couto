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
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.engine.VisibleActivity

class KeyboardRole(private val context: Context) : SystemRole {
    private val owner = DeviceOwner(context)
    private val inputMethods = context.getSystemService(InputMethodManager::class.java)

    override fun holders(): RoleHolders {
        val (system, others) = keyboards().map { it.packageName }.partition(context.packageManager::isSystem)
        return RoleHolders(active(), system.toSet(), others.toSet())
    }

    override fun giveTo(app: String) {
        val keyboard = keyboards().first { it.packageName == app }
        owner.policies.setSecureSetting(owner.admin, Settings.Secure.DEFAULT_INPUT_METHOD, keyboard.id)
    }

    private fun keyboards(): List<InputMethodInfo> = inputMethods.enabledInputMethodList.filter { keyboard ->
        canType(List(keyboard.subtypeCount) { keyboard.getSubtypeAt(it).mode })
    }

    private fun active(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)
            ?.packageName
}

fun canType(modes: List<String>): Boolean = modes.isEmpty() || "keyboard" in modes

class DialerRole(private val context: Context) : SystemRole {
    private val owner = DeviceOwner(context)
    private val telecom = context.getSystemService(TelecomManager::class.java)

    override fun holders(): RoleHolders {
        val dialers = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_DIAL), 0)
            .map { it.activityInfo.packageName }
            .toSet()
        val system = setOfNotNull(telecom?.systemDialerPackage) intersect dialers
        return RoleHolders(
            active = telecom?.defaultDialerPackage,
            system = system,
            others = dialers - system,
            canChange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
    }

    override fun giveTo(app: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) owner.policies.setDefaultDialerApplication(app)
    }
}

class HomeRole(private val context: Context) : LauncherRole {
    private val packageManager = context.packageManager
    private val owner = DeviceOwner(context)
    private var forced: ComponentName? = null
    private var isForcedKnown = false

    override fun holders(): RoleHolders = launchers().holders()

    fun homes(): Set<VisibleActivity> = launchers().homes()

    override fun avoid(blocked: Set<String>) {
        val wanted = if (blocked.none(installed()::contains)) null else preferred()
        if (isForcedKnown && wanted == forced) return
        release()
        if (wanted != null) owner.policies.addPersistentPreferredActivity(owner.admin, homeFilter(), wanted)
        forced = wanted
    }

    override fun release() {
        if (isForcedKnown && forced == null) return
        systemLaunchers().forEach {
            owner.policies.clearPackagePersistentPreferredActivities(owner.admin, it.activityInfo.packageName)
        }
        forced = null
        isForcedKnown = true
    }

    private fun launchers() = Launchers(
        active = packageManager.resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY)?.toHomeActivity(),
        system = systemLaunchers().map { it.toHomeActivity() },
        installed = packageManager.queryIntentActivities(home(), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { it.toHomeActivity() },
    )

    private fun ResolveInfo.toHomeActivity() =
        HomeActivity(VisibleActivity(activityInfo.packageName, activityInfo.targetActivity ?: activityInfo.name), priority)

    private fun installed(): Set<String> =
        packageManager.queryIntentActivities(home(), 0).map { it.activityInfo.packageName }.toSet()

    private fun preferred(): ComponentName? =
        systemLaunchers().maxByOrNull { it.priority }?.activityInfo?.let { ComponentName(it.packageName, it.name) }

    private fun systemLaunchers(): List<ResolveInfo> =
        packageManager.queryIntentActivities(home(), PackageManager.MATCH_SYSTEM_ONLY)
            .filter { it.priority >= 0 && it.activityInfo.packageName != context.packageName }

    private fun home() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    private fun homeFilter() = IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_HOME)
        addCategory(Intent.CATEGORY_DEFAULT)
    }
}

private fun PackageManager.isSystem(app: String): Boolean = try {
    getApplicationInfo(app, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
} catch (_: PackageManager.NameNotFoundException) {
    false
}
