package io.github.mateof.couto.trebello

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mateof.couto.couto
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val LONGEST_BROADCAST_MILLIS = 45_000L

class SyncAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.couto
        val pending = goAsync()
        val sync = app.scope.launch { app.trebello.syncIfDue() }
        app.scope.launch {
            withTimeoutOrNull(LONGEST_BROADCAST_MILLIS) { sync.join() }
            pending.finish()
        }
    }
}
