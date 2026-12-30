package io.github.mateof.couto.policy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.webkit.WebView
import io.github.mateof.couto.lock.EmergencyDialer

private const val STATUS_BAR_SERVICE = "android.permission.STATUS_BAR_SERVICE"
private const val ACTION_REQUEST_PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS"
private const val ACTION_IMS_SERVICE = "android.telephony.ims.ImsService"

class EssentialPackages(private val context: Context) {
    private val packageManager = context.packageManager

    fun resolve(): Set<String> =
        setOfNotNull(context.packageName, activeKeyboard(), WebView.getCurrentWebViewPackage()?.packageName) +
            callPackages() +
            telephony() +
            systemUi() +
            launchers() +
            packageInstallers() +
            handlersOf(Intent(ACTION_REQUEST_PERMISSIONS)) +
            handlersOf(Intent(Settings.ACTION_SETTINGS))

    fun callPackages(): Set<String> {
        val telecom = context.getSystemService(TelecomManager::class.java)
        return setOfNotNull(telecom?.defaultDialerPackage, telecom?.systemDialerPackage) +
            EmergencyDialer.entryPoints.flatMap(::handlersOf)
    }

    fun launchers(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val default = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        return handlersOf(home) + setOfNotNull(default?.activityInfo?.packageName)
    }

    private fun telephony(): Set<String> =
        packageManager.getPackagesForUid(Process.PHONE_UID).orEmpty().toSet() +
            setOfNotNull(
                Telephony.Sms.CONTENT_URI.authority
                    ?.let { packageManager.resolveContentProvider(it, 0) }
                    ?.packageName,
            ) +
            handlersOf(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", "", null))) +
            packageManager.queryIntentServices(Intent(ACTION_IMS_SERVICE), PackageManager.MATCH_SYSTEM_ONLY)
                .map { it.serviceInfo.packageName }

    private fun packageInstallers(): Set<String> {
        val file = Uri.parse("content://${context.packageName}/package")
        return handlersOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/vnd.android.package-archive"),
        ) + handlersOf(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", context.packageName, null)))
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
