package io.github.mateof.couto.lockedboot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mateof.couto.couto

class LockedBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED || context.couto.isUnlocked) return
        context.couto.lockedBoot.startIfLost()
    }
}
