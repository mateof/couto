package io.github.mateof.couto.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.startService(
            Intent(context, DebugCommandService::class.java)
                .setAction(intent.action)
                .putExtras(intent),
        )
    }
}
