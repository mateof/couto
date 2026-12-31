package io.github.mateof.couto.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mateof.couto.couto

class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in startActions) return
        context.couto.userUnlocked()
        MonitorService.startIfDeviceOwner(context)
    }

    private companion object {
        val startActions = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
