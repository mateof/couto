package io.github.mateof.couto.debug

import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.alarm.AlarmSpeaker
import io.github.mateof.couto.policy.AppSuspender

class DebugCoutoApp : CoutoApp() {
    @Volatile
    var refusedApp: String? = null

    @Volatile
    var isSpeakerBroken = false

    override fun createSuspender(): AppSuspender = RefusingSuspender(super.createSuspender()) { refusedApp }

    override fun createSpeaker(): AlarmSpeaker = BreakableSpeaker(super.createSpeaker()) { isSpeakerBroken }
}

private class BreakableSpeaker(private val speaker: AlarmSpeaker, private val isBroken: () -> Boolean) : AlarmSpeaker by speaker {
    override fun play() {
        if (isBroken()) error("The speaker was broken over adb")
        speaker.play()
    }
}

private class RefusingSuspender(
    private val suspender: AppSuspender,
    private val refusedApp: () -> String?,
) : AppSuspender by suspender {
    override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> {
        val refused = if (isSuspended) emptySet() else apps.filter { it == refusedApp() }.toSet()
        return suspender.setSuspended(apps - refused, isSuspended) + refused
    }
}
