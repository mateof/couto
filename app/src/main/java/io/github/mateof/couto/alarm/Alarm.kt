package io.github.mateof.couto.alarm

import io.github.mateof.couto.data.StateStore
import java.time.Duration
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val RING_MILLIS = 10_000L
private const val CHECK_MILLIS = 1_000L

interface AlarmSpeaker {
    val isMuted: Boolean
    val loudest: Int
    var volume: Int

    fun play()

    fun stop()
}

class Alarm(
    private val store: StateStore,
    private val speaker: AlarmSpeaker,
    private val isInCall: () -> Boolean,
    private val elapsedMillis: () -> Long,
    private val wakePhoneIn: (Duration?) -> Unit,
    private val onFailure: (RuntimeException) -> Unit,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var isLost = false

    @Volatile
    private var isRinging = false
    private var isPlaying = false
    private var quietUntilMillis = 0L
    private var hasFailed = false
    private var hasLeft = false

    val isSilenced: Boolean
        @Synchronized get() = isPlaying && speaker.isMuted

    val isFailing: Boolean
        @Synchronized get() = isLost && hasFailed

    fun lostMode(isOn: Boolean) {
        change { isLost = isOn }
    }

    fun quietFor(time: Duration) {
        change { quietUntilMillis = elapsedMillis() + time.toMillis() }
        scheduleWakeUp(time)
    }

    fun endQuiet() {
        change { quietUntilMillis = 0 }
        scheduleWakeUp(null)
    }

    fun check() {
        change {}
    }

    fun stop() {
        change {
            isLost = false
            isRinging = false
        }
    }

    @Synchronized
    fun leaveSounding() {
        hasLeft = true
        isLost = false
        isPlaying = false
        scheduleWakeUp(null)
    }

    fun takeOver(isLost: Boolean) {
        change {
            isPlaying = true
            this.isLost = isLost
        }
    }

    suspend fun ring(): String? {
        try {
            check(change { isRinging = true }) { "The alarm could not sound" }
            if (isSilenced) return "alarma_silenciada"
            return withTimeoutOrNull(RING_MILLIS) {
                while (!isInCall()) delay(CHECK_MILLIS)
                "en_llamada"
            }
        } finally {
            change { isRinging = false }
        }
    }

    suspend fun run() {
        while (true) {
            val hasWorked = refresh()
            if (isRinging || isLost || !hasWorked) withTimeoutOrNull(CHECK_MILLIS) { wake.receive() } else wake.receive()
        }
    }

    @Synchronized
    private fun change(change: () -> Unit): Boolean {
        change()
        wake.trySend(Unit)
        return refresh()
    }

    @Synchronized
    private fun refresh(): Boolean = try {
        when {
            hasLeft -> Unit
            mustPlay() -> play()
            else -> beQuiet()
        }
        hasFailed = false
        true
    } catch (error: RuntimeException) {
        hasFailed = true
        onFailure(error)
        false
    }

    private fun scheduleWakeUp(time: Duration?) = try {
        wakePhoneIn(time)
    } catch (error: RuntimeException) {
        onFailure(error)
    }

    private fun mustPlay(): Boolean {
        val isStillLost = isLost && store.state.value.lostMode != null
        return (isRinging || (isStillLost && elapsedMillis() >= quietUntilMillis)) && !isInCall()
    }

    private fun play() {
        isPlaying = true
        if (!speaker.isMuted) raiseVolume()
        speaker.play()
    }

    private fun beQuiet() {
        if (isPlaying) speaker.stop()
        isPlaying = false
        giveVolumeBack()
    }

    private fun raiseVolume() {
        store.update { if (it.alarmVolumeBefore == null) it.copy(alarmVolumeBefore = speaker.volume) else it }
        if (speaker.volume != speaker.loudest) speaker.volume = speaker.loudest
    }

    private fun giveVolumeBack() {
        val before = store.state.value.alarmVolumeBefore ?: return
        speaker.volume = before
        check(speaker.isMuted || speaker.volume == before) { "Android did not give the volume back" }
        store.update { it.copy(alarmVolumeBefore = null) }
    }
}
