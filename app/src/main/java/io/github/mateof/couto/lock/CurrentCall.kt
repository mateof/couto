package io.github.mateof.couto.lock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager

class CurrentCall(private val context: Context) {
    private val telecom = context.getSystemService(TelecomManager::class.java)

    fun isActive(): Boolean = canReadPhoneState() && telecom?.isInCall == true

    fun show() {
        if (canReadPhoneState()) telecom?.showInCallScreen(false)
    }

    private fun canReadPhoneState() =
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
}
