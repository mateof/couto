package io.github.mateof.couto.policy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import io.github.mateof.couto.lock.EmergencyDialer

private const val STATUS_BAR_SERVICE = "android.permission.STATUS_BAR_SERVICE"

class EssentialPackages(private val context: Context) {
    private val packageManager = context.packageManager

    fun resolve(): Set<String> =
        setOfNotNull(context.packageName, activeKeyboard()) +
            callPackages() +
            systemUi() +
            handlersOf(Intent(Settings.ACTION_SETTINGS)) +
            handlersOf(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", "", null)))

    fun callPackages(): Set<String> {
        val telecom = context.getSystemService(TelecomManager::class.java)
        return setOfNotNull(telecom?.defaultDialerPackage, telecom?.systemDialerPackage) +
            EmergencyDialer.entryPoints.flatMap(::handlersOf)
    }

    private fun activeKeyboard(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)
            ?.packageName

    private fun systemUi(): Set<String> =
        packageManager
            .getPackagesHoldingPermissions(
                arrayOf(STATUS_BAR_SERVICE),
                PackageManager.MATCH_SYSTEM_ONLY,
            )
            .map { it.packageName }
            .toSet()

    private fun handlersOf(intent: Intent): Set<String> =
        packageManager.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY)
            .map { it.activityInfo.packageName }
            .toSet()
}
