package io.github.mateof.couto.lock

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log

object EmergencyDialer {
    private const val ACTION_EMERGENCY_DIAL = "com.android.phone.EmergencyDialer.DIAL"
    private const val ACTION_POWER_MENU_EMERGENCY = "android.intent.action.DIAL_EMERGENCY"

    val entryPoints = listOf(Intent(ACTION_EMERGENCY_DIAL), Intent(ACTION_POWER_MENU_EMERGENCY))

    fun canOpen(context: Context): Boolean = findDialer(context) != null

    fun open(context: Context) {
        val dialer = findDialer(context) ?: return
        try {
            context.startActivity(dialer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (error: ActivityNotFoundException) {
            Log.e("CoutoEmergency", "No dialer could be opened", error)
        } catch (error: SecurityException) {
            Log.e("CoutoEmergency", "The dialer cannot be opened", error)
        }
    }

    private fun findDialer(context: Context): Intent? =
        listOf(Intent(ACTION_EMERGENCY_DIAL), Intent(Intent.ACTION_DIAL))
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
}
