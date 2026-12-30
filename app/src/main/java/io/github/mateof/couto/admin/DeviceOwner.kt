package io.github.mateof.couto.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

class DeviceOwner(context: Context) {
    private val packageName = context.packageName

    val admin = ComponentName(context, AdminReceiver::class.java)
    val policies: DevicePolicyManager = context.getSystemService(DevicePolicyManager::class.java)

    val isActive: Boolean
        get() = policies.isDeviceOwnerApp(packageName)
}
