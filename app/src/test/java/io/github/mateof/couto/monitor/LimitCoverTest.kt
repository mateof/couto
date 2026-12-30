package io.github.mateof.couto.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitCoverTest {
    @Test
    fun `a blocked app is covered in every cycle in which its notice is not on screen`() {
        repeat(3) { assertEquals("video", appToCover(setOf("video"), shownApp = null, isCallVisible = false)) }
        assertEquals("video", appToCover(setOf("video"), shownApp = "game", isCallVisible = false))
    }

    @Test
    fun `an app already covered or not blocked opens no notice`() {
        assertNull(appToCover(setOf("video"), shownApp = "video", isCallVisible = false))
        assertNull(appToCover(emptySet(), shownApp = null, isCallVisible = false))
    }

    @Test
    fun `a call is never covered and the dialer is when it ends`() {
        assertNull(appToCover(setOf("dialer"), shownApp = null, isCallVisible = true))
        assertEquals("dialer", appToCover(setOf("dialer"), shownApp = null, isCallVisible = false))
    }

    @Test
    fun `the dialer is a call only while someone is talking and the emergency one always`() {
        fun isCall(visible: String, isInCall: Boolean) =
            isCallVisible(setOf(visible), callApps = setOf("dialer"), emergencyApps = setOf("emergency"), isInCall)

        assertTrue(isCall("dialer", isInCall = true))
        assertFalse(isCall("dialer", isInCall = false))
        assertFalse(isCall("video", isInCall = true))
        assertTrue(isCall("emergency", isInCall = false))
    }

    @Test
    fun `a dialer that also handles emergencies is a call only while someone is talking`() {
        fun isCall(isInCall: Boolean) = isCallVisible(setOf("dialer"), setOf("dialer"), setOf("dialer"), isInCall)

        assertFalse(isCall(isInCall = false))
        assertTrue(isCall(isInCall = true))
    }
}
