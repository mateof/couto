package io.github.mateof.couto.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseReportTest {
    private val test = TestStorage()
    private val done = ReleaseStatus.Done(setOf("video"), setOf("social"), setOf("no_factory_reset"))

    @Test
    fun `the result survives the end of the process`() {
        ReleaseReport(test.open()).show(done)

        assertEquals(done, ReleaseReport(test.open()).status.value)
    }

    @Test
    fun `while releasing Couto does not manage the phone`() {
        val report = ReleaseReport(test.open())
        assertTrue(report.canManage(isDeviceOwner = true))
        assertFalse(report.canManage(isDeviceOwner = false))

        report.show(ReleaseStatus.Running)

        assertFalse(report.canManage(isDeviceOwner = true))
    }

    @Test
    fun `a release cut off by the end of the process is noticed once and Couto manages again`() {
        ReleaseReport(test.open()).show(ReleaseStatus.Running)

        val report = ReleaseReport(test.open())
        assertTrue(report.wasInterrupted)
        assertTrue(report.canManage(isDeviceOwner = true))
        report.show(statusAfterInterruption(isDeviceOwner = true) { emptySet() })

        assertFalse(ReleaseReport(test.open()).wasInterrupted)
    }

    @Test
    fun `cut off after leaving the device owner it ends as released and says what stays paused`() {
        assertEquals(
            ReleaseStatus.Done(pausedApps = setOf("video")),
            statusAfterInterruption(isDeviceOwner = false) { setOf("video") },
        )
    }

    @Test
    fun `a result saved before it had a status is still a finished release`() {
        test.damage("released.json", test.main, content = "{\"pausedApps\":[\"video\"],\"failedSteps\":[]}")

        assertEquals(ReleaseStatus.Done(setOf("video")), ReleaseReport(test.open()).status.value)
    }

    @Test
    fun `when Couto manages the phone again the old result is forgotten`() {
        ReleaseReport(test.open()).apply {
            show(done)
            forgetDone()
            assertEquals(ReleaseStatus.None, status.value)
        }

        assertEquals(ReleaseStatus.None, ReleaseReport(test.open()).status.value)
    }

    @Test
    fun `a stopped release is not forgotten when coming back to the screen`() {
        val report = ReleaseReport(test.open())
        report.show(ReleaseStatus.StillPaused(setOf("video")))
        report.forgetDone()

        assertEquals(ReleaseStatus.StillPaused(setOf("video")), report.status.value)
    }
}
