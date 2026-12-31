package io.github.mateof.couto.location

import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.Tracking
import java.time.Instant
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

data class Sharing(val tracking: Tracking? = null, val isLocating: Boolean = false) {
    val isActive: Boolean
        get() = tracking != null || isLocating
}

sealed interface Located {
    data class Found(val position: Position, val isFresh: Boolean) : Located
    data class NotFound(val problem: String) : Located
}

class LocationSharing(
    private val store: StateStore,
    private val switch: LocationSwitch,
    private val source: PositionSource,
    private val now: () -> Instant,
    private val showService: () -> Unit,
    private val showAsked: (Instant) -> Unit,
) {
    private val current = MutableStateFlow(Sharing())
    private val refreshed = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    @Volatile
    private var problem: String? = null

    @Volatile
    var isServiceShown = false

    @Volatile
    var recorded: Tracking? = null

    val sharing: StateFlow<Sharing> = current.asStateFlow()
    val refreshes: SharedFlow<Unit> = refreshed.asSharedFlow()

    val permission: String
        get() = when {
            problem != null && !isReady -> "falta"
            switch.isGranted -> "ok"
            else -> "no_disponible"
        }

    val appliedTracking: String?
        get() = recorded?.takeIf { it == current.value.tracking && isReady && it.id != store.state.value.lostMode?.id }?.id

    private val isReady: Boolean
        get() = switch.isGranted && switch.isOn

    fun refresh(tracking: Tracking?) {
        change { it.copy(tracking = tracking) }
        refreshed.tryEmit(Unit)
    }

    fun requestSeen() {
        store.update { if (it.locatedAt == null || it.locatedSeenAt != null) it else it.copy(locatedSeenAt = now()) }
    }

    fun stop() = change { Sharing() }

    suspend fun locate(lastRecorded: () -> Position?): Located {
        val askedAt = now()
        store.update { it.copy(locatedAt = askedAt, locatedSeenAt = null) }
        showAsked(askedAt)
        try {
            change { it.copy(isLocating = true) }
            val fresh = if (isReady) merge(flow<Position?> { emit(source.current()) }, current.filter { !it.isLocating }.map { null }).first() else null
            if (!current.value.isLocating) return Located.NotFound("interrumpida")
            if (fresh != null) return Located.Found(fresh, isFresh = true)
            val known = listOfNotNull(lastRecorded(), if (switch.isGranted) source.lastKnown else null).maxByOrNull { it.at }
            return known?.let { Located.Found(it, isFresh = false) } ?: Located.NotFound(problem ?: "sin_posicion")
        } finally {
            change { it.copy(isLocating = false) }
        }
    }

    @Synchronized
    private fun change(change: (Sharing) -> Sharing) {
        current.value = change(current.value)
        if (!current.value.isActive) return giveBack()
        problem = prepare()
        if (problem == null && !isServiceShown) showService()
    }

    private fun prepare(): String? {
        if (!switch.isGranted) switch.grant()
        if (!switch.isGranted) return "sin_permiso"
        if (!switch.isOn) {
            store.update { it.copy(isLocationBorrowed = true) }
            switch.turn(true)
        }
        return if (switch.isOn) null else "ubicacion_apagada"
    }

    private fun giveBack() {
        if (!store.state.value.isLocationBorrowed) return
        switch.turn(false)
        store.update { it.copy(isLocationBorrowed = false) }
    }
}
