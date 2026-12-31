package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceReleaseTest {
    private val done = mutableListOf<String>()
    private val failures = mutableListOf<String>()

    private fun release(
        suspender: AppSuspender,
        ours: Set<String> = emptySet(),
        steps: List<ReleaseStep> = listOf(ReleaseStep("restrictions") { done += "restrictions" }),
    ) = DeviceRelease(suspender, { ours }, { steps }, { done += "owner" }) { step, _ -> failures += step }

    @Test
    fun `leaving the lock silences the alarm and clears the lock screen before giving the launcher back`() {
        val steps = lockReleaseSteps({ done += "alarm" }, { done += "location" }, { done += "message" }, { done += "lock" }, { done += "launcher" })

        release(TestSuspender(), steps = steps).run(leavePausedApps = false)

        assertEquals(listOf("alarm", "location", "message", "lock", "launcher", "owner"), done)
        assertEquals(listOf("alarm", "location", "lock_screen_message", "screen_lock", "launcher"), steps.map { it.name })
    }

    @Test
    fun `an app that stays paused stops the release before anything is undone`() {
        val suspender = TestSuspender("video", "game").apply { refused += "video" }

        val result = release(suspender).run(leavePausedApps = false)

        assertEquals(ReleaseResult.StillPaused(setOf("video")), result)
        assertEquals(emptyList<String>(), done)
        assertEquals(3, suspender.calls.count { it.first == setOf("video") })
        assertEquals(setOf("video"), suspender.byCouto)
    }

    @Test
    fun `trying again releases the phone when the app can be resumed`() {
        val suspender = TestSuspender("video").apply { refused += "video" }
        val release = release(suspender)
        release.run(leavePausedApps = false)
        suspender.refused.clear()

        assertEquals(ReleaseResult.Released(emptySet(), emptySet(), emptyList()), release.run(leavePausedApps = false))
        assertEquals(listOf("restrictions", "owner"), done)
    }

    @Test
    fun `releasing anyway ends and says which apps stay paused`() {
        val suspender = TestSuspender("video").apply { refused += "video" }

        assertEquals(ReleaseResult.Released(setOf("video"), emptySet(), emptyList()), release(suspender).run(leavePausedApps = true))
        assertEquals(listOf("restrictions", "owner"), done)
    }

    @Test
    fun `an app paused only by another app does not stop the release`() {
        val suspender = TestSuspender().apply { byOthers += "social" }

        assertEquals(ReleaseResult.Released(emptySet(), emptySet(), emptyList()), release(suspender).run(leavePausedApps = false))
    }

    @Test
    fun `an app that Android resumed for Couto and another app keeps paused does not stop the release and is named`() {
        val suspender = TestSuspender("video").apply { byOthers += setOf("video", "social") }

        assertEquals(
            ReleaseResult.Released(emptySet(), pausedByOthers = setOf("video"), emptyList()),
            release(suspender, ours = setOf("video")).run(leavePausedApps = false),
        )
    }

    @Test
    fun `an app uninstalled at that moment does not stop the release`() {
        val suspender = object : AppSuspender {
            override fun suspended() = setOf("gone")
            override fun isSuspended(app: String) = false
            override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> =
                throw IllegalArgumentException("Unknown package")
        }

        assertEquals(ReleaseResult.Released(emptySet(), emptySet(), emptyList()), release(suspender).run(leavePausedApps = false))
        assertEquals(listOf("restrictions", "owner"), done)
    }

    @Test
    fun `a restriction that fails is reported and the release still ends`() {
        val steps = listOf(
            ReleaseStep("no_factory_reset") { throw SecurityException("not allowed") },
            ReleaseStep("support_message") { done += "support_message" },
        )

        val result = release(TestSuspender(), steps = steps).run(leavePausedApps = false)

        assertEquals(ReleaseResult.Released(emptySet(), emptySet(), listOf("no_factory_reset")), result)
        assertEquals(listOf("support_message", "owner"), done)
        assertEquals(listOf("no_factory_reset"), failures)
    }
}
