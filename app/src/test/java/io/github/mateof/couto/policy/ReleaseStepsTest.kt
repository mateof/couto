package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseStepsTest {
    @Test
    fun `a step that fails is reported and does not stop the ones after it`() {
        val done = mutableListOf<String>()
        val failures = mutableMapOf<String, String?>()

        val pending = runEveryStep(
            listOf(
                ReleaseStep("screen lock") { done += "screen lock" },
                ReleaseStep("video") { error("still suspended") },
                ReleaseStep("no_factory_reset") { throw SecurityException("not allowed") },
                ReleaseStep("device owner") { done += "device owner" },
            ),
        ) { step, error -> failures[step] = error.message }

        assertEquals(listOf("screen lock", "device owner"), done)
        assertEquals(listOf("video", "no_factory_reset"), pending)
        assertEquals(mapOf("video" to "still suspended", "no_factory_reset" to "not allowed"), failures)
    }
}
