package io.github.mateof.couto.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseReportTest {
    private val test = TestStorage()
    private val done = ReleaseStatus.Done(setOf("video"), setOf("no_factory_reset"))

    @Test
    fun `the result survives the end of the process`() {
        ReleaseReport(test.open()).show(done)

        assertEquals(done, ReleaseReport(test.open()).status.value)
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
