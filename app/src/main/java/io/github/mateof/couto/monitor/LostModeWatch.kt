package io.github.mateof.couto.monitor

class LostModeWatch(
    private val showScreen: () -> Unit,
    private val soundAlarm: (isOn: Boolean) -> Unit,
    private val giveQuiet: () -> Unit,
) {
    private var shownId: String? = null
    private var mustShowAgain = false
    private var wasDialingEmergencies = false

    fun screenTurnedOff() {
        mustShowAgain = true
    }

    fun check(id: String?, isInteractive: Boolean, isInCall: Boolean) {
        val canBeCovered = mustShowAgain && isInteractive && !isInCall
        try {
            if (id != null && (id != shownId || canBeCovered)) showScreen()
            shownId = id
            if (canBeCovered) mustShowAgain = false
        } finally {
            soundAlarm(id != null)
        }
    }

    fun checkEmergencies(isDialing: Boolean) {
        if (isDialing && !wasDialingEmergencies) giveQuiet()
        wasDialingEmergencies = isDialing
    }
}
