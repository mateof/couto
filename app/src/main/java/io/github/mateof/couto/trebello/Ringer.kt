package io.github.mateof.couto.trebello

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.delay

private const val RING_MILLIS = 10_000

class Ringer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    suspend fun ring(): String? {
        if (audio.isStreamMute(AudioManager.STREAM_ALARM)) return "alarma_silenciada"
        val previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            check(tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, RING_MILLIS)) { "Android did not play the tone" }
            delay(RING_MILLIS.toLong())
        } finally {
            tone.release()
            audio.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0)
        }
        return null
    }
}
