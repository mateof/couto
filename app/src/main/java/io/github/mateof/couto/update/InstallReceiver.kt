package io.github.mateof.couto.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import io.github.mateof.couto.couto
import io.github.mateof.couto.monitor.MonitorService
import kotlinx.coroutines.launch

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        Log.i("CoutoUpdate", "Android answered $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        MonitorService.startIfDeviceOwner(context)
        val app = context.couto
        app.scope.launch { app.updating { installFinished(sessionId, status) } }
    }
}
