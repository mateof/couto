package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class CallAppsTest {
    @Test
    fun `the emergency app is essential and allowed while locked although it also dials`() {
        val apps = CallApps(
            RoleHolders(active = "chosen", system = setOf("system"), others = setOf("chosen", "emergency")),
            emergency = setOf("emergency"),
        )

        assertEquals(setOf("system", "emergency"), apps.essential)
        assertEquals(setOf("system", "emergency", "chosen"), apps.allowedWhileLocked)
        assertEquals(setOf("system", "chosen", "emergency"), apps.dialers)
    }
}
