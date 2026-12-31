package io.github.mateof.couto.lockedboot

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.github.mateof.couto.couto
import io.github.mateof.couto.monitor.MonitorService

class LockedBootService : Service() {
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) couto.lockedBoot.work.screenTurnedOff() else couto.lockedBoot.work.check()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
        )
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        super.onDestroy()
    }

    @SuppressLint("ForegroundServiceType", "InlinedApi")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            MonitorService.notification(this),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
        if (couto.isUnlocked) {
            MonitorService.startIfDeviceOwner(this)
            stopSelf()
            return START_NOT_STICKY
        }
        couto.lockedBoot.work.run()
        return START_STICKY
    }

    private companion object {
        const val NOTIFICATION_ID = 4
    }
}
