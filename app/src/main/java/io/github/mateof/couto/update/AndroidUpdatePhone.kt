package io.github.mateof.couto.update

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.Log
import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.lock.CurrentCall
import java.io.Closeable
import java.io.File
import java.net.HttpURLConnection
import java.time.Duration
import java.time.Instant

class AndroidUpdatePhone(private val app: CoutoApp) : UpdatePhone {
    private val packages = app.packageManager
    private val installer = packages.packageInstaller
    private val power = app.getSystemService(PowerManager::class.java)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val owner = DeviceOwner(app)
    private val currentCall = CurrentCall(app)

    override val canInstall: Boolean
        get() = app.releaseReport.canManage(owner.isActive)

    override val installed: ApkIdentity by lazy {
        identityFrom(packages.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES))
    }

    override fun now(): Instant {
        app.time.refresh()
        return app.time.instant()
    }

    override fun network(isUnmeteredOnly: Boolean): UpdateNetwork? {
        val network = connectivity.activeNetwork ?: return null
        val isUnmetered = connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        if (isUnmeteredOnly && !isUnmetered) return null
        return UpdateNetwork { app.openUpdateConnection(network, it) as HttpURLConnection }
    }

    @Suppress("DEPRECATION")
    override fun identityOf(apk: File): ApkIdentity? =
        packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)?.let(::identityFrom)

    override fun reasonToWait(trigger: UpdateTrigger): WaitReason? = reasonToWait(
        trigger = trigger,
        isLost = trigger != UpdateTrigger.RESCUE && app.store.state.value.lostMode != null,
        isInCall = currentCall.isActive(),
        isInteractive = power.isInteractive,
    )

    override fun prepareInstall(apk: File): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_POLICY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("couto.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
        }
        return sessionId
    }

    override fun install(sessionId: Int) {
        val result = PendingIntent.getBroadcast(app, sessionId, Intent(app, InstallReceiver::class.java), mutable or PendingIntent.FLAG_UPDATE_CURRENT)
        installer.openSession(sessionId).use { it.commit(result.intentSender) }
    }

    override fun abandonInstalls(except: Int?) {
        try {
            installer.mySessions.map { it.sessionId }.filter { it != except }.forEach(installer::abandonSession)
        } catch (error: RuntimeException) {
            reportFailure(error)
        }
    }

    override fun keepAwake(): Closeable {
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "couto:update").apply { acquire(longestAwake.toMillis()) }
        return Closeable { if (lock.isHeld) lock.release() }
    }

    override fun reportFailure(error: Throwable) {
        Log.e("CoutoUpdate", "The update failed", error)
    }

    private fun identityFrom(info: PackageInfo) = ApkIdentity(
        app = info.packageName,
        versionCode = info.longVersionCode,
        signers = info.signingInfo?.apkContentsSigners.orEmpty().map { sha256(it.toByteArray()) }.toSet(),
    )

    private companion object {
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val longestAwake: Duration = ReleaseServer.longestDownload + Duration.ofMinutes(1)
    }
}
