package io.github.mateof.couto.location

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import io.github.mateof.couto.couto
import io.github.mateof.couto.engine.TrackSampler
import io.github.mateof.couto.engine.Tracking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

class LocationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notifier by lazy { LocationNotifier(this) }
    private val power by lazy { getSystemService(PowerManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ForegroundServiceType", "InlinedApi")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sharing = couto.location
        try {
            ServiceCompat.startForeground(
                this,
                LocationNotifier.SHARING_ID,
                notifier.sharing(sharing.sharing.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (error: RuntimeException) {
            Log.e("CoutoLocation", "Android did not let the location be shared", error)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!sharing.isServiceShown) follow(sharing)
        sharing.isServiceShown = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        couto.location.isServiceShown = false
        super.onDestroy()
    }

    private fun follow(sharing: LocationSharing) {
        scope.launch {
            sharing.sharing.collect {
                if (it.isActive) return@collect notifier.showSharing(it)
                sharing.isServiceShown = false
                stopSelf()
            }
        }
        scope.launch {
            sharing.sharing.map { it.tracking }.distinctUntilChanged().collectLatest { if (it != null) record(it, sharing) }
        }
    }

    private suspend fun record(tracking: Tracking, sharing: LocationSharing) {
        val sampler = TrackSampler(tracking.every)
        val interval = MutableStateFlow(sampler.interval(power.isInteractive, couto.time.instant()))
        sharing.recorded = tracking
        couto.monitor.evaluateSoon()
        try {
            interval.collectLatest { every ->
                merge(couto.positions.updates(every), sharing.refreshes.map { null }).collect { position ->
                    if (position != null && sampler.keep(position)) couto.trebello.moved(position)
                    interval.value = sampler.interval(power.isInteractive, couto.time.instant())
                }
            }
        } finally {
            sharing.recorded = null
        }
    }

    companion object {
        fun start(context: Context) {
            context.startService(Intent(context, LocationService::class.java))
        }
    }
}
