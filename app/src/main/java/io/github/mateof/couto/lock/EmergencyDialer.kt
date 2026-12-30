package io.github.mateof.couto.lock

import android.content.Context
import android.content.Intent

object EmergencyDialer {
    private const val ACTION_EMERGENCY_DIAL = "com.android.phone.EmergencyDialer.DIAL"
    private const val ACTION_POWER_MENU_EMERGENCY = "android.intent.action.DIAL_EMERGENCY"

    val entryPoints = listOf(Intent(ACTION_EMERGENCY_DIAL), Intent(ACTION_POWER_MENU_EMERGENCY))

    fun open(context: Context) {
        val emergency = Intent(ACTION_EMERGENCY_DIAL)
        val intent = when (emergency.resolveActivity(context.packageManager)) {
            null -> Intent(Intent.ACTION_DIAL)
            else -> emergency
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
