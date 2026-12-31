package io.github.mateof.couto.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock

private const val TONE_MILLIS = 10_000

class SystemSpeaker(context: Context) : AlarmSpeaker {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private var tone: ToneGenerator? = null
    private var startedAtMillis = 0L

    override val isMuted: Boolean
        get() = audio.isStreamMute(AudioManager.STREAM_ALARM)

    override val loudest: Int
        get() = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)

    override var volume: Int
        get() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        set(value) = audio.setStreamVolume(AudioManager.STREAM_ALARM, value, 0)

    override fun play() {
        val current = tone
        if (current != null && SystemClock.elapsedRealtime() - startedAtMillis < TONE_MILLIS) return
        if (current == null) audio.requestAudioFocus(focus)
        val generator = current ?: ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).also { tone = it }
        if (!generator.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, TONE_MILLIS)) {
            stop()
            error("Android did not play the tone")
        }
        startedAtMillis = SystemClock.elapsedRealtime()
    }

    override fun stop() {
        tone?.release()
        tone = null
        audio.abandonAudioFocusRequest(focus)
    }
}
