package io.github.mateof.couto.policy

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.provider.Telephony
import android.webkit.WebView
import io.github.mateof.couto.lock.EmergencyDialer

private const val STATUS_BAR_SERVICE = "android.permission.STATUS_BAR_SERVICE"
private const val ACTION_REQUEST_PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS"
private const val ACTION_IMS_SERVICE = "android.telephony.ims.ImsService"

class EssentialPackages(private val context: Context) {
    private val packageManager = context.packageManager
    private val keyboard = KeyboardRole(context)
    private val dialer = DialerRole(context)
    private val launcher = HomeRole(context)

    fun resolve(): Set<String> =
        setOfNotNull(context.packageName, WebView.getCurrentWebViewPackage()?.packageName) +
            keyboard.holders().system +
            launcher.holders().system +
            callApps().essential +
            telephony() +
            systemUi() +
            packageInstallers() +
            packageManager.systemHandlersOf(Intent(ACTION_REQUEST_PERMISSIONS)) +
            packageManager.systemHandlersOf(Intent(Settings.ACTION_SETTINGS))

    fun callPackages(): Set<String> = callApps().allowedWhileLocked

    fun callApps() = CallApps(
        dialer = dialer.holders(),
        emergency = EmergencyDialer.entryPoints.flatMap(packageManager::systemHandlersOf).toSet(),
    )

    fun systemDialogs(): Set<String> =
        dialogsAllowedWhileLocked(
            permissions = packageManager.systemHandlersOf(Intent(ACTION_REQUEST_PERMISSIONS)),
            choosers = packageManager.systemHandlersOf(Intent(Intent.ACTION_CHOOSER)),
            settings = packageManager.systemHandlersOf(Intent(Settings.ACTION_SETTINGS)),
        )

    private fun telephony(): Set<String> =
        packageManager.getPackagesForUid(Process.PHONE_UID).orEmpty().toSet() +
            setOfNotNull(
                Telephony.Sms.CONTENT_URI.authority
                    ?.let { packageManager.resolveContentProvider(it, 0) }
                    ?.packageName,
            ) +
            packageManager.systemHandlersOf(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", "", null))) +
            packageManager.queryIntentServices(Intent(ACTION_IMS_SERVICE), PackageManager.MATCH_SYSTEM_ONLY)
                .map { it.serviceInfo.packageName }

    private fun packageInstallers(): Set<String> {
        val file = Uri.parse("content://${context.packageName}/package")
        return packageManager.systemHandlersOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/vnd.android.package-archive"),
        ) + packageManager.systemHandlersOf(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", context.packageName, null)),
        )
    }

    private fun systemUi(): Set<String> =
        packageManager
            .getPackagesHoldingPermissions(
                arrayOf(STATUS_BAR_SERVICE),
                PackageManager.MATCH_SYSTEM_ONLY,
            )
            .map { it.packageName }
            .toSet()
}

fun dialogsAllowedWhileLocked(permissions: Set<String>, choosers: Set<String>, settings: Set<String>): Set<String> =
    permissions + (choosers - settings)

fun PackageManager.systemHandlersOf(intent: Intent): Set<String> =
    queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY)
        .map { it.activityInfo.packageName }
        .toSet()
