package io.github.mateof.couto.policy

import io.github.mateof.couto.engine.LostMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LockScreenMessageTest {
    @Test
    fun `the lock screen of Android shows the message and the phone that there are`() {
        assertEquals("Llama, por favor · 600 000 000", LostMode("3c9", "Llama, por favor", "600 000 000").lockScreenText())
        assertEquals("600 000 000", LostMode("3c9", phone = "600 000 000").lockScreenText())
        assertNull(LostMode("3c9").lockScreenText())
    }
}
