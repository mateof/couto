package io.github.mateof.couto.update

import android.content.pm.PackageInstaller
import java.time.Duration
import java.time.Instant

enum class UpdateTrigger { AUTOMATIC, PARENT, RESCUE }

enum class WaitReason { UNMETERED_NETWORK, CALL, SCREEN_ON, LOST_MODE }

data class ApkIdentity(val app: String, val versionCode: Long, val signers: Set<String>)

fun reasonToWait(trigger: UpdateTrigger, isLost: Boolean, isInCall: Boolean, isInteractive: Boolean): WaitReason? = when {
    trigger != UpdateTrigger.RESCUE && isLost -> WaitReason.LOST_MODE
    isInCall -> WaitReason.CALL
    trigger == UpdateTrigger.AUTOMATIC && isInteractive -> WaitReason.SCREEN_ON
    else -> null
}

fun problemWith(apk: ApkIdentity?, installed: ApkIdentity, release: Release): UpdateProblem? = when {
    apk == null -> UpdateProblem.DAMAGED
    apk.app != installed.app -> UpdateProblem.OTHER_APP
    apk.versionCode != release.versionCode || apk.versionCode <= installed.versionCode -> UpdateProblem.WRONG_VERSION
    apk.signers.isEmpty() || apk.signers != installed.signers -> UpdateProblem.OTHER_SIGNER
    else -> null
}

fun problemOf(installStatus: Int): UpdateProblem = when (installStatus) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> UpdateProblem.NEEDS_CONFIRMATION
    PackageInstaller.STATUS_FAILURE_BLOCKED -> UpdateProblem.BLOCKED
    PackageInstaller.STATUS_FAILURE_INVALID -> UpdateProblem.DAMAGED
    PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateProblem.NO_SPACE
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> UpdateProblem.INCOMPATIBLE
    PackageInstaller.STATUS_FAILURE_TIMEOUT -> UpdateProblem.NO_ANSWER
    else -> UpdateProblem.REJECTED
}

fun LastCheck.isDue(now: Instant): Boolean =
    hasPassed(at, if (failures == 0) checkEvery else retryDelay(shortRetry, checkEvery, failures), now)

fun FailedUpdate.canRetry(now: Instant): Boolean =
    hasPassed(at, if (problem in passing) retryDelay(shortRetry, checkEvery, count) else retryDelay(longRetry, longestRetry, count), now)

fun FailedUpdate.canRetry(trigger: UpdateTrigger, now: Instant): Boolean = when (trigger) {
    UpdateTrigger.PARENT -> true
    UpdateTrigger.RESCUE -> problem == UpdateProblem.NO_CONNECTION || canRetry(now)
    UpdateTrigger.AUTOMATIC -> canRetry(now)
}

fun UpdateRecord.canUseMeteredNetwork(now: Instant): Boolean =
    unmeteredWaitSince != null && hasPassed(unmeteredWaitSince, longestUnmeteredWait, now)

fun UpdateRecord.canRescue(now: Instant): Boolean = rescuedAt == null || hasPassed(rescuedAt, rescueEvery, now)

fun Installing.isLate(now: Instant): Boolean = hasPassed(since, longestInstall, now)

private fun hasPassed(since: Instant, wait: Duration, now: Instant): Boolean = Duration.between(since, now).abs() >= wait

private fun retryDelay(first: Duration, longest: Duration, failures: Int): Duration =
    minOf(first.multipliedBy(1L shl (failures - 1).coerceIn(0, MOST_DOUBLINGS)), longest)

private const val MOST_DOUBLINGS = 10
private val checkEvery = Duration.ofHours(6)
private val shortRetry = Duration.ofMinutes(15)
private val longRetry = Duration.ofHours(1)
private val longestRetry = Duration.ofDays(3)
private val longestUnmeteredWait = Duration.ofDays(3)
private val rescueEvery = Duration.ofMinutes(15)
private val longestInstall = Duration.ofMinutes(10)
private val passing = setOf(UpdateProblem.NO_CONNECTION, UpdateProblem.UNEXPECTED_ANSWER, UpdateProblem.NO_SPACE)
