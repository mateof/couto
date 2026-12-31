package io.github.mateof.couto.update

import android.content.pm.PackageInstaller
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {
    private val now = Instant.parse("2027-01-10T10:00:00Z")
    private val installed = ApkIdentity("couto", 1000, setOf("key"))
    private val release = Release("0.2.0", 2000, "hash")
    private val good = ApkIdentity("couto", 2000, setOf("key"))

    @Test
    fun `an automatic update waits for the screen to turn off and one asked by a parent does not`() {
        assertEquals(WaitReason.SCREEN_ON, reasonToWait(UpdateTrigger.AUTOMATIC, isLost = false, isInCall = false, isInteractive = true))
        assertNull(reasonToWait(UpdateTrigger.AUTOMATIC, isLost = false, isInCall = false, isInteractive = false))
        assertNull(reasonToWait(UpdateTrigger.PARENT, isLost = false, isInCall = false, isInteractive = true))
    }

    @Test
    fun `lost mode stops every update except the rescue`() {
        assertEquals(WaitReason.LOST_MODE, reasonToWait(UpdateTrigger.AUTOMATIC, isLost = true, isInCall = false, isInteractive = false))
        assertEquals(WaitReason.LOST_MODE, reasonToWait(UpdateTrigger.PARENT, isLost = true, isInCall = true, isInteractive = true))
        assertNull(reasonToWait(UpdateTrigger.RESCUE, isLost = true, isInCall = false, isInteractive = true))
        assertEquals(WaitReason.CALL, reasonToWait(UpdateTrigger.RESCUE, isLost = true, isInCall = true, isInteractive = true))
    }

    @Test
    fun `a call makes every update wait`() = UpdateTrigger.entries.forEach {
        assertEquals(WaitReason.CALL, reasonToWait(it, isLost = false, isInCall = true, isInteractive = false))
        assertEquals(WaitReason.CALL, reasonToWait(it, isLost = false, isInCall = true, isInteractive = true))
    }

    @Test
    fun `only a newer Couto signed with the same key has no problem`() {
        assertNull(problemWith(good, installed, release))
        assertEquals(UpdateProblem.DAMAGED, problemWith(null, installed, release))
        assertEquals(UpdateProblem.OTHER_APP, problemWith(good.copy(app = "other"), installed, release))
        assertEquals(UpdateProblem.OTHER_SIGNER, problemWith(good.copy(signers = setOf("other")), installed, release))
        assertEquals(UpdateProblem.OTHER_SIGNER, problemWith(good.copy(signers = setOf("key", "other")), installed, release))
        assertEquals(UpdateProblem.OTHER_SIGNER, problemWith(good.copy(signers = emptySet()), installed.copy(signers = emptySet()), release))
    }

    @Test
    fun `the version must be the announced one and newer than the installed one`() {
        assertEquals(UpdateProblem.WRONG_VERSION, problemWith(good.copy(versionCode = 3000), installed, release))
        assertEquals(UpdateProblem.WRONG_VERSION, problemWith(good.copy(versionCode = 1000), installed, release.copy(versionCode = 1000)))
        assertEquals(UpdateProblem.WRONG_VERSION, problemWith(good.copy(versionCode = 900), installed, release.copy(versionCode = 900)))
    }

    @Test
    fun `every failure of the Android installer has its problem`() {
        val problems = mapOf(
            PackageInstaller.STATUS_PENDING_USER_ACTION to UpdateProblem.NEEDS_CONFIRMATION,
            PackageInstaller.STATUS_FAILURE to UpdateProblem.REJECTED,
            PackageInstaller.STATUS_FAILURE_BLOCKED to UpdateProblem.BLOCKED,
            PackageInstaller.STATUS_FAILURE_ABORTED to UpdateProblem.REJECTED,
            PackageInstaller.STATUS_FAILURE_INVALID to UpdateProblem.DAMAGED,
            PackageInstaller.STATUS_FAILURE_CONFLICT to UpdateProblem.REJECTED,
            PackageInstaller.STATUS_FAILURE_STORAGE to UpdateProblem.NO_SPACE,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE to UpdateProblem.INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_TIMEOUT to UpdateProblem.NO_ANSWER,
            99 to UpdateProblem.REJECTED,
        )
        problems.forEach { (status, problem) -> assertEquals("status $status", problem, problemOf(status)) }
    }

    @Test
    fun `it checks every 6 hours and sooner after a failure`() {
        val check = LastCheck(now, CheckResult.UP_TO_DATE)
        assertFalse(check.isDue(now + Duration.ofMinutes(359)))
        assertTrue(check.isDue(now + Duration.ofHours(6)))

        val waits = (1..7).map { failures -> minutesUntil { check.copy(failures = failures).isDue(it) } }
        assertEquals(listOf(15, 30, 60, 120, 240, 360, 360), waits)
    }

    @Test
    fun `a version that fails waits longer each time and at most 3 days`() {
        val failed = FailedUpdate(now, UpdateProblem.REJECTED, 1)
        val waits = (1..9).map { count -> minutesUntil { failed.copy(count = count).canRetry(it) } / 60 }
        assertEquals(listOf(1, 2, 4, 8, 16, 32, 64, 72, 72), waits)
        assertFalse(failed.copy(count = 5000).canRetry(now + Duration.ofHours(71)))
    }

    @Test
    fun `a lost connection is retried sooner than a rejected version`() {
        assertEquals(15, minutesUntil { FailedUpdate(now, UpdateProblem.NO_CONNECTION, 1).canRetry(it) })
    }

    @Test
    fun `a clock moved back does not stop the updates`() {
        val before = now - Duration.ofDays(400)
        assertTrue(LastCheck(now, CheckResult.UP_TO_DATE).isDue(before))
        assertTrue(FailedUpdate(now, UpdateProblem.REJECTED, 8).canRetry(before))
        assertTrue(Installing(1, now).isLate(before))
        assertFalse(Installing(1, now).isLate(now - Duration.ofMinutes(4)))
    }

    private fun minutesUntil(isReady: (Instant) -> Boolean) =
        (0..10_000).first { isReady(now + Duration.ofMinutes(it.toLong())) }
}
