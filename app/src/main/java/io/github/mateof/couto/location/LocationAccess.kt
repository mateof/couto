package io.github.mateof.couto.location

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import io.github.mateof.couto.admin.DeviceOwner

interface LocationSwitch {
    val isGranted: Boolean
    val isOn: Boolean

    fun grant()

    fun turn(isOn: Boolean)
}

class LocationAccess(private val context: Context) : LocationSwitch {
    private val owner = DeviceOwner(context)
    private val manager = context.getSystemService(LocationManager::class.java)

    override val isGranted: Boolean
        get() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override val isOn: Boolean
        get() = manager.isLocationEnabled

    override fun grant() = permissions.forEach { permission ->
        listOf(DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED).forEach {
            owner.policies.setPermissionGrantState(owner.admin, context.packageName, permission, it)
        }
    }

    override fun turn(isOn: Boolean) = owner.policies.setLocationEnabled(owner.admin, isOn)

    private companion object {
        val permissions = listOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )
    }
}
