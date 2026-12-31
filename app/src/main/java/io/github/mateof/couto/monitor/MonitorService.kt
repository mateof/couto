package io.github.mateof.couto.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.mateof.couto.MainActivity
import io.github.mateof.couto.R
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.couto
import io.github.mateof.couto.lock.ScreenLock
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.OwnerPolicies
import io.github.mateof.couto.update.UpdateJob

class MonitorService : Service() {
    private val screenReceiver = receiver {
        couto.monitor.evaluateSoon()
        couto.trebello.syncSoon()
    }
    private val screenOffReceiver = receiver {
        couto.monitor.screenTurnedOff()
        couto.trebello.screenTurnedOff()
        couto.updateSoon()
    }
    private val packageReceiver = receiver { couto.monitor.appsChanged() }

    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        private var usable: Network? = null

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network == usable || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
            usable = network
            couto.trebello.networkValidated()
            couto.updateSoon()
        }

        override fun onAvailable(network: Network) = couto.trebello.networkChanged()

        override fun onLost(network: Network) {
            usable = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ownerPolicies().applySoon()
        registerReceivers()
        connectivity.registerDefaultNetworkCallback(networkCallback)
        WatchdogJob.schedule(this)
        UpdateJob.schedule(this)
        val screenLock = ScreenLock(this)
        if (screenLock.isActive) screenLock.show()
    }

    override fun onDestroy() {
        listOf(screenReceiver, screenOffReceiver, packageReceiver).forEach(::unregisterReceiver)
        connectivity.unregisterNetworkCallback(networkCallback)
        super.onDestroy()
    }

    @SuppressLint("ForegroundServiceType", "InlinedApi")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(this),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        couto.monitor.evaluateSoon()
        return START_STICKY
    }

    private fun ownerPolicies() = OwnerPolicies(
        scope = couto.scope,
        releaseThread = couto.monitor.dispatcher,
        canManage = { couto.releaseReport.canManage(DeviceOwner(this).isActive) },
        isSetUp = { couto.store.state.value.isSetUp },
        grantPermissions = ::grantOwnPermissions,
        applyRestrictions = { BaseRestrictions(this).apply() },
    )

    private fun grantOwnPermissions() {
        val owner = DeviceOwner(this)
        ownPermissions().forEach {
            owner.policies.setPermissionGrantState(
                owner.admin,
                packageName,
                it,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
            )
        }
    }

    private fun ownPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE)
        }

    private fun registerReceivers() {
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
        )
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        registerReceiver(
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            },
        )
    }

    private fun receiver(action: () -> Unit) = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = action()
    }

    companion object {
        private const val CHANNEL_ID = "monitor"
        private const val NOTIFICATION_ID = 1

        fun startIfDeviceOwner(context: Context) = context.couto.startMonitor()

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorService::class.java))
        }

        fun notification(context: Context): Notification {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.monitor_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.monitor_title))
                .setContentText(context.getString(R.string.monitor_text))
                .setContentIntent(openApp(context))
                .setOngoing(true)
                .build()
        }

        private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
