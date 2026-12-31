package io.github.mateof.couto.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.PowerManager
import android.os.SystemClock
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.monitor.TimeSource
import java.time.Duration
import kotlin.math.ceil
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

interface PositionSource {
    val lastKnown: Position?

    suspend fun current(): Position?
}

@SuppressLint("MissingPermission")
class LocationSource(private val context: Context, private val time: TimeSource) : PositionSource {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "couto:location")
        .apply { setReferenceCounted(false) }

    override val lastKnown: Position?
        get() = providers().mapNotNull(manager::getLastKnownLocation).map(::position).maxByOrNull { it.at }

    override suspend fun current(): Position? = updates(shortestInterval).best(LONGEST_WAIT_MILLIS)

    fun updates(every: Duration): Flow<Position> = callbackFlow {
        val listener = LocationListener {
            wakeLock.acquire(AWAKE_MILLIS)
            trySend(position(it))
        }
        providers().forEach { manager.requestLocationUpdates(it, every.toMillis(), 0f, context.mainExecutor, listener) }
        awaitClose { manager.removeUpdates(listener) }
    }

    private fun providers() = manager.allProviders.filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }

    private fun position(location: Location) = Position(
        at = time.instant().minusNanos(SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos),
        latitude = rounded(location.latitude),
        longitude = rounded(location.longitude),
        accuracyMeters = if (location.hasAccuracy()) ceil(location.accuracy).toInt() else UNKNOWN_ACCURACY_METERS,
    )

    private fun rounded(degrees: Double) = Math.round(degrees * DEGREE_PARTS) / DEGREE_PARTS

    private companion object {
        const val DEGREE_PARTS = 1_000_000.0
        val shortestInterval: Duration = Duration.ofSeconds(1)
        const val LONGEST_WAIT_MILLIS = 20_000L
        const val AWAKE_MILLIS = 10_000L
        const val UNKNOWN_ACCURACY_METERS = 1_000
    }
}
