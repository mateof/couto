package io.github.mateof.couto.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LostModeWatchTest {
    private val done = mutableListOf<String>()
    private var showScreen = { done += "show" }
    private var soundAlarm = { isOn: Boolean -> done += "sound $isOn" }
    private val watch = LostModeWatch({ showScreen() }, { soundAlarm(it) }, { done += "quiet" })

    private fun after(step: () -> Unit): List<String> {
        done.clear()
        step()
        return done.toList()
    }

    private fun check(id: String?, isInteractive: Boolean = true, isInCall: Boolean = false) =
        after { watch.check(id, isInteractive, isInCall) }

    @Test
    fun `a lost phone is shown once and sounds until it is found`() {
        assertEquals(listOf("sound false"), check(null))
        assertEquals(listOf("show", "sound true"), check("one"))
        assertEquals(listOf("sound true"), check("one"))
        assertEquals(listOf("show", "sound true"), check("two"))
        assertEquals(listOf("sound false"), check(null))
        assertEquals(listOf("show", "sound true"), check("two"))
    }

    @Test
    fun `it is shown again when the screen is turned on because another app could be over it`() {
        check("one")
        watch.screenTurnedOff()

        assertEquals(listOf("sound true"), check("one", isInteractive = false))
        assertEquals(listOf("show", "sound true"), check("one"))
        assertEquals(listOf("sound true"), check("one"))
    }

    @Test
    fun `during a call it waits to be shown again until the call ends`() {
        check("one")
        watch.screenTurnedOff()

        assertEquals(listOf("sound true"), check("one", isInCall = true))
        assertEquals(listOf("show", "sound true"), check("one"))
    }

    @Test
    fun `an alarm that fails does not keep the screen from being shown`() {
        soundAlarm = { error("broken") }

        assertEquals(listOf("show"), after { assertThrows(IllegalStateException::class.java) { watch.check("one", isInteractive = true, isInCall = false) } })
    }

    @Test
    fun `a screen that could not be shown does not keep the alarm quiet and is tried again`() {
        showScreen = { error("rejected") }
        assertEquals(listOf("sound true"), after { assertThrows(IllegalStateException::class.java) { watch.check("one", isInteractive = true, isInCall = false) } })

        showScreen = { done += "show" }
        assertEquals(listOf("show", "sound true"), check("one"))
    }

    @Test
    fun `dialing an emergency gives quiet once each time it is opened`() {
        val dialing = { isDialing: Boolean -> after { watch.checkEmergencies(isDialing) } }

        assertEquals(emptyList<String>(), dialing(false))
        assertEquals(listOf("quiet"), dialing(true))
        assertEquals(emptyList<String>(), dialing(true))
        assertEquals(emptyList<String>(), dialing(false))
        assertEquals(listOf("quiet"), dialing(true))
    }
}
