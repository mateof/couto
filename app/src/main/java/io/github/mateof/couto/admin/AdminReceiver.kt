package io.github.mateof.couto.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import io.github.mateof.couto.monitor.MonitorService

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        MonitorService.startIfDeviceOwner(context)
    }
}
