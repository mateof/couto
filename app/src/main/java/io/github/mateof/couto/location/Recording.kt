package io.github.mateof.couto.location

import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.TrackSampler
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull

private const val GOOD_METERS = 50

suspend fun TrackSampler.record(
    updates: (Duration) -> Flow<Position>,
    refreshes: Flow<Unit>,
    isInteractive: () -> Boolean,
    now: () -> Instant,
    onKept: (Position) -> Unit,
) {
    val current = MutableStateFlow(interval(isInteractive(), now()))
    current.collectLatest { every ->
        merge(updates(every), refreshes.map { null }).collect { position ->
            if (position != null && keep(position)) onKept(position)
            current.value = interval(isInteractive(), now())
        }
    }
}

suspend fun Flow<Position>.best(longestWaitMillis: Long): Position? {
    var best: Position? = null
    withTimeoutOrNull(longestWaitMillis) {
        onEach { found -> if (best.let { it == null || found.accuracyMeters <= it.accuracyMeters }) best = found }
            .firstOrNull { it.accuracyMeters <= GOOD_METERS }
    }
    return best
}
