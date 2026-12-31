package io.github.mateof.couto.lock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log

class FamilyCall(private val context: Context) {
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)

    @Suppress("DEPRECATION")
    fun isPossible(): Boolean =
        canCall() && telecom != null && telephony?.isVoiceCapable == true && telephony.simState == TelephonyManager.SIM_STATE_READY

    fun start(phone: String) {
        if (!canCall()) return
        try {
            telecom?.placeCall(Uri.fromParts("tel", phone, null), Bundle.EMPTY)
        } catch (error: SecurityException) {
            Log.e("CoutoFamilyCall", "Android did not let the family be called", error)
        }
    }

    private fun canCall() = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
}
