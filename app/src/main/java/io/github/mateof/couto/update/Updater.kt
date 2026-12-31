package io.github.mateof.couto.update

import android.content.pm.PackageInstaller
import io.github.mateof.couto.data.Disk
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.SyncedDisk
import io.github.mateof.couto.data.valueOrNull
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface UpdateActivity {
    data object Checking : UpdateActivity
    data class Downloading(val percent: Int?) : UpdateActivity
    data object Installing : UpdateActivity
}

sealed interface UpdateOutcome {
    data object UpToDate : UpdateOutcome
    data class CheckFailed(val result: CheckResult) : UpdateOutcome
    data class Waiting(val reason: WaitReason) : UpdateOutcome
    data class Failed(val problem: UpdateProblem) : UpdateOutcome
    data object Installing : UpdateOutcome
}

data class UpdateStatus(
    val record: UpdateRecord = UpdateRecord(),
    val activity: UpdateActivity? = null,
    val waiting: WaitReason? = null,
)

interface UpdatePhone {
    val canInstall: Boolean
    val installed: ApkIdentity

    fun now(): Instant

    fun network(isUnmeteredOnly: Boolean): UpdateNetwork?

    fun identityOf(apk: File): ApkIdentity?

    fun reasonToWait(trigger: UpdateTrigger): WaitReason?

    @Throws(IOException::class)
    fun prepareInstall(apk: File): Int

    @Throws(IOException::class)
    fun install(sessionId: Int)

    fun abandonInstalls(except: Int?)

    fun keepAwake(): Closeable

    fun reportFailure(error: Throwable)
}

private class UpdateStopped : RuntimeException("The update was stopped")

class Updater(
    storage: Storage,
    private val directory: File,
    private val server: ReleaseServer,
    private val phone: UpdatePhone,
    private val disk: Disk = SyncedDisk,
) {
    private val file = storage.updateFile()
    private val turn = Mutex()
    private val stops = AtomicInteger()

    @Volatile
    private var stopsAtStart = 0
    private val current = MutableStateFlow(UpdateStatus(file.read().valueOrNull() ?: UpdateRecord()))

    val status: StateFlow<UpdateStatus> = current.asStateFlow()

    private val record: UpdateRecord
        get() = current.value.record

    suspend fun check() {
        turn.withLock {
            work {
                unlessInstalling {
                    checkNow(network = phone.network(isUnmeteredOnly = false))
                    outcomeOfCheck()
                }
            }
        }
    }

    suspend fun updateNow(): UpdateOutcome = turn.withLock {
        work {
            unlessInstalling {
                checkNow(network = phone.network(isUnmeteredOnly = false))
                advance(UpdateTrigger.PARENT)
            }
        }
    }

    suspend fun updateToTheEnd(): UpdateOutcome {
        val outcome = updateNow()
        if (outcome != UpdateOutcome.Installing) return outcome
        val ended = withTimeoutOrNull(LONGEST_INSTALL_MILLIS) { status.first { it.record.installing == null } }
        return UpdateOutcome.Failed(ended?.record?.failed?.problem ?: UpdateProblem.NO_ANSWER)
    }

    suspend fun updateWhenPossible() {
        if (!phone.canInstall || !turn.tryLock()) return
        try {
            work {
                unlessInstalling {
                    checkIfDue()
                    advance(UpdateTrigger.AUTOMATIC)
                }
            }
        } finally {
            turn.unlock()
        }
    }

    suspend fun rescue() {
        if (!phone.canInstall || !turn.tryLock()) return
        try {
            work {
                unlessInstalling {
                    if (canStartRescue()) {
                        phone.network(isUnmeteredOnly = false)?.let(::checkNow)
                        advance(UpdateTrigger.RESCUE)
                    } else {
                        outcomeOfCheck()
                    }
                }
            }
        } finally {
            turn.unlock()
        }
    }

    suspend fun installFinished(sessionId: Int, androidCode: Int) {
        turn.withLock {
            work {
                val isExpected = record.installing?.sessionId == sessionId
                if (isExpected && androidCode != PackageInstaller.STATUS_SUCCESS) fail(problemOf(androidCode), androidCode)
                outcomeOfCheck()
            }
        }
    }

    suspend fun stop() {
        stops.incrementAndGet()
        withTimeoutOrNull(LONGEST_STOP_MILLIS) { turn.withLock {} }
        phone.abandonInstalls(except = null)
        withTimeoutOrNull(LONGEST_ANSWER_MILLIS) { status.first { it.record.installing == null } }
    }

    fun forget() {
        stops.incrementAndGet()
        file.delete()
        current.value = UpdateStatus()
        directory.deleteRecursively()
        phone.abandonInstalls(except = null)
    }

    private suspend fun work(action: () -> UpdateOutcome): UpdateOutcome = withContext(Dispatchers.IO) {
        stopsAtStart = stops.get()
        try {
            phone.keepAwake().use {
                settle()
                action()
            }
        } catch (_: UpdateStopped) {
            directory.deleteRecursively()
            UpdateOutcome.Failed(UpdateProblem.REJECTED)
        } catch (error: Throwable) {
            failAfter(error)
        } finally {
            current.update { it.copy(activity = null) }
        }
    }

    private fun failAfter(error: Throwable): UpdateOutcome = try {
        phone.reportFailure(error)
        fail(UpdateProblem.REJECTED)
    } catch (_: Throwable) {
        UpdateOutcome.Failed(UpdateProblem.REJECTED)
    }

    private fun canStartRescue(): Boolean {
        val isPossible = phone.network(isUnmeteredOnly = false) != null || record.release?.let(::apkOf)?.exists() == true
        return isPossible && record.canRescue(phone.now()) && save(record.copy(rescuedAt = phone.now()))
    }

    private fun unlessInstalling(action: () -> UpdateOutcome): UpdateOutcome =
        if (record.installing == null) action() else UpdateOutcome.Installing

    private fun settle() {
        if (record.release.isInstalled()) {
            save(UpdateRecord(lastCheck = record.lastCheck?.copy(result = CheckResult.UP_TO_DATE), rescuedAt = record.rescuedAt))
        }
        if (record.installing?.isLate(phone.now()) == true) fail(UpdateProblem.NO_ANSWER)
        phone.abandonInstalls(except = record.installing?.sessionId)
        val kept = record.release?.let { setOf(apkOf(it), partOf(it)) }.orEmpty()
        directory.listFiles().orEmpty().filter { it !in kept }.forEach(File::deleteRecursively)
    }

    private fun checkIfDue() {
        if (record.lastCheck?.isDue(phone.now()) == false) return
        phone.network(isUnmeteredOnly = false)?.let(::checkNow)
    }

    private fun checkNow(network: UpdateNetwork?) {
        show(UpdateActivity.Checking)
        when (val answer = network?.let(server::latest) ?: Announcement.NoConnection) {
            is Announcement.Latest -> if (answer.release.isInstalled()) checked(CheckResult.UP_TO_DATE) else found(answer.release)
            Announcement.NoReleases -> checked(CheckResult.NO_RELEASES)
            Announcement.NoConnection -> checkFailed(CheckResult.NO_CONNECTION)
            Announcement.Unexpected -> checkFailed(CheckResult.UNEXPECTED_ANSWER)
        }
    }

    private fun found(release: Release) = save(
        record.copy(
            lastCheck = LastCheck(phone.now(), CheckResult.AVAILABLE),
            release = release,
            failed = record.failed.takeIf { release == record.release },
        ),
    )

    private fun checked(result: CheckResult) = save(UpdateRecord(LastCheck(phone.now(), result), rescuedAt = record.rescuedAt))

    private fun checkFailed(result: CheckResult) =
        save(record.copy(lastCheck = LastCheck(phone.now(), result, (record.lastCheck?.failures ?: 0) + 1)))

    private fun outcomeOfCheck(): UpdateOutcome {
        val lastCheck = record.lastCheck
        return if (lastCheck == null || lastCheck.failures == 0) UpdateOutcome.UpToDate else UpdateOutcome.CheckFailed(lastCheck.result)
    }

    private fun advance(trigger: UpdateTrigger): UpdateOutcome {
        val release = record.release ?: return outcomeOfCheck()
        if (!phone.canInstall) return fail(UpdateProblem.NOT_DEVICE_OWNER)
        val failed = record.failed
        if (failed != null && !failed.canRetry(trigger, phone.now())) return UpdateOutcome.Failed(failed.problem)
        if (phone.reasonToWait(trigger) == WaitReason.LOST_MODE) return wait(WaitReason.LOST_MODE)
        val apk = apkOf(release)
        if (!apk.exists() || problemIn(apk, release) != null) {
            val isUnmeteredOnly = trigger == UpdateTrigger.AUTOMATIC && !record.canUseMeteredNetwork(phone.now())
            val network = phone.network(isUnmeteredOnly)
            if (network == null && isUnmeteredOnly) return waitForUnmeteredNetwork()
            if (network == null) return fail(UpdateProblem.NO_CONNECTION)
            download(network, release, apk)?.let { return fail(it) }
            save(record.copy(unmeteredWaitSince = null))
        }
        phone.reasonToWait(trigger)?.let {
            if (trigger == UpdateTrigger.PARENT) save(record.copy(failed = null))
            return wait(it)
        }
        return install(apk)
    }

    private fun waitForUnmeteredNetwork(): UpdateOutcome {
        if (record.unmeteredWaitSince == null) save(record.copy(unmeteredWaitSince = phone.now()))
        return wait(WaitReason.UNMETERED_NETWORK)
    }

    private fun download(network: UpdateNetwork, release: Release, apk: File): UpdateProblem? {
        apk.delete()
        directory.mkdirs()
        val partial = partOf(release)
        val isWhole = partial.exists() && sha256(partial) == release.sha256
        val failure = if (isWhole) {
            null
        } else {
            server.download(network, release, partial, ::hasRoomFor) {
                stopIfAsked()
                show(UpdateActivity.Downloading(it))
            }
        }
        val problem = failure
            ?: problemIn(partial, release)
            ?: UpdateProblem.NO_SPACE.takeUnless { partial.renameTo(apk) }
        if (problem != null && problem != UpdateProblem.NO_CONNECTION) partial.delete()
        return problem
    }

    private fun hasRoomFor(bytes: Long) = disk.freeBytes(directory) >= bytes * COPIES_WHILE_INSTALLING + FREE_BYTES_TO_LEAVE

    private fun problemIn(apk: File, release: Release): UpdateProblem? =
        if (sha256(apk) != release.sha256) UpdateProblem.DAMAGED else problemWith(phone.identityOf(apk), phone.installed, release)

    private fun install(apk: File): UpdateOutcome {
        if (!phone.canInstall) return fail(UpdateProblem.NOT_DEVICE_OWNER)
        show(UpdateActivity.Installing)
        val session = phone.prepareInstall(apk)
        save(record.copy(installing = Installing(session, phone.now())))
        phone.install(session)
        return UpdateOutcome.Installing
    }

    private fun wait(reason: WaitReason): UpdateOutcome {
        current.update { it.copy(waiting = reason) }
        return UpdateOutcome.Waiting(reason)
    }

    private fun fail(problem: UpdateProblem, androidCode: Int? = null): UpdateOutcome {
        val count = (record.failed?.count ?: 0) + 1
        save(record.copy(failed = FailedUpdate(phone.now(), problem, count, androidCode), installing = null))
        if (problem != UpdateProblem.NO_CONNECTION) directory.deleteRecursively()
        phone.abandonInstalls(except = null)
        return UpdateOutcome.Failed(problem)
    }

    private fun show(activity: UpdateActivity) = current.update { it.copy(activity = activity, waiting = null) }

    private fun save(record: UpdateRecord): Boolean {
        stopIfAsked()
        current.update { it.copy(record = record, waiting = null) }
        return phone.canInstall && file.save(record)
    }

    private fun stopIfAsked() {
        if (stops.get() != stopsAtStart) throw UpdateStopped()
    }

    private fun apkOf(release: Release) = File(directory, "couto-${release.versionCode}.apk")

    private fun partOf(release: Release) = File(directory, "${release.sha256}.part")

    private fun Release?.isInstalled() = this != null && versionCode <= phone.installed.versionCode

    private companion object {
        const val COPIES_WHILE_INSTALLING = 3
        const val FREE_BYTES_TO_LEAVE = 32L * 1024 * 1024
        const val LONGEST_INSTALL_MILLIS = 10 * 60_000L
        const val LONGEST_STOP_MILLIS = 10_000L
        const val LONGEST_ANSWER_MILLIS = 15_000L
    }
}
