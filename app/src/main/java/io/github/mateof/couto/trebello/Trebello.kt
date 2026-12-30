package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.engine.ClockAnchor
import java.security.GeneralSecurityException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

enum class SyncProblem { NO_CONNECTION, REFUSED, UNEXPECTED_ANSWER, TOKEN_LOST }

data class SyncStatus(
    val lastSync: Instant? = null,
    val problem: SyncProblem? = null,
    val misunderstood: List<String> = emptyList(),
)

enum class PairResult { LINKED, WRONG_CODE, NO_CONNECTION, TOO_MANY_ATTEMPTS, NOT_SAVED, UNEXPECTED_ANSWER }

interface PhoneSide {
    val isInteractive: Boolean

    fun now(): Instant

    fun describe(): PhoneDescription

    fun learnTime(anchor: ClockAnchor)

    fun wakeIn(waitMillis: Long?)

    fun rulesChanged()

    fun reportFailure(error: Exception)
}

class Trebello(
    private val links: LinkStore,
    private val store: StateStore,
    private val api: DeviceApi,
    private val plan: SyncPlan,
    private val phone: PhoneSide,
) {
    private val turn = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val current = MutableStateFlow(SyncStatus())

    @Volatile
    private var etag: String? = null

    val link: StateFlow<Link?> = links.link
    val status: StateFlow<SyncStatus> = current.asStateFlow()

    suspend fun run() {
        while (true) {
            syncOnce()
            val waitMillis = if (canSync()) plan.waitMillis else null
            phone.wakeIn(waitMillis)
            if (waitMillis == null) wake.receive() else withTimeoutOrNull(waitMillis) { wake.receive() }
        }
    }

    fun syncSoon() {
        plan.askNow()
        wake.trySend(Unit)
    }

    fun screenTurnedOff() {
        plan.sleep()
        wake.trySend(Unit)
    }

    suspend fun syncIfDue() {
        syncOnce()
        wake.trySend(Unit)
    }

    suspend fun pair(server: ServerAddress, code: String): PairResult = withContext(Dispatchers.IO) {
        when (val reply = api.pair(server, code, phone.describe())) {
            is Reply.Success -> finishPairing(server, reply)
            is Reply.Refused -> when {
                reply.error == "invalid_code" -> PairResult.WRONG_CODE
                reply.status == TOO_MANY_REQUESTS -> PairResult.TOO_MANY_ATTEMPTS
                else -> PairResult.UNEXPECTED_ANSWER
            }
            Reply.NoConnection -> PairResult.NO_CONNECTION
            Reply.Unchanged, Reply.Revoked, is Reply.Unexpected -> PairResult.UNEXPECTED_ANSWER
        }
    }

    suspend fun unlink(): Boolean = withContext(Dispatchers.IO) {
        val link = link.value ?: return@withContext true
        val token = links.token(link)
        forget()
        when {
            link.isRevoked -> true
            token == null -> false
            else -> api.unpair(link.servers, token).let { it is Reply.Success || it == Reply.Revoked }
        }
    }

    fun forget() {
        links.clear()
        etag = null
        current.value = SyncStatus()
        wake.trySend(Unit)
    }

    private fun canSync() = link.value?.isRevoked == false && store.state.value.isSetUp

    private suspend fun syncOnce() = withContext(Dispatchers.IO) {
        turn.withLock {
            val link = link.value
            if (link != null && canSync() && plan.waitMillis == 0L) sync(link)
        }
    }

    private suspend fun finishPairing(server: ServerAddress, reply: Reply.Success): PairResult {
        val body = reply.body ?: return PairResult.UNEXPECTED_ANSWER
        val token: String
        try {
            token = body.text("token")
            turn.withLock {
                links.create(
                    server = server,
                    lan = lanAddress(body.textOrNull("lanUrl")),
                    deviceId = body.section("device").text("id"),
                    appName = body.section("app").text("name"),
                    token = token,
                )
                etag = null
                current.value = SyncStatus()
            }
        } catch (_: Misunderstood) {
            return PairResult.UNEXPECTED_ANSWER
        } catch (error: GeneralSecurityException) {
            phone.reportFailure(error)
            return PairResult.NOT_SAVED
        }
        learnTime(body, reply)
        plan.restart()
        syncIfDue()
        return PairResult.LINKED
    }

    private fun sync(link: Link) {
        plan.started()
        val failure = try {
            exchange(link)
        } catch (error: RuntimeException) {
            phone.reportFailure(error)
            Failure(SyncProblem.UNEXPECTED_ANSWER)
        }
        if (!canSync()) return
        if (failure == null) {
            plan.succeeded(phone.isInteractive)
            current.value = current.value.copy(lastSync = phone.now(), problem = null)
        } else {
            plan.failed(phone.isInteractive, failure.retryAfter)
            current.value = current.value.copy(problem = failure.problem)
        }
    }

    private fun exchange(link: Link): Failure? {
        val token = links.token(link) ?: return Failure(SyncProblem.TOKEN_LOST)
        return when (val reply = api.state(link.servers, token, etag)) {
            is Reply.Success -> receive(link, reply)
            Reply.Unchanged -> null
            Reply.Revoked -> null.also { links.revoke(link) }
            Reply.NoConnection -> Failure(SyncProblem.NO_CONNECTION)
            is Reply.Refused -> Failure(SyncProblem.REFUSED, reply.retryAfter)
            is Reply.Unexpected -> Failure(SyncProblem.UNEXPECTED_ANSWER, reply.retryAfter)
        }
    }

    private fun receive(link: Link, reply: Reply.Success): Failure? {
        val body = reply.body
        val received = body?.let { readState(it, link.deviceId) } ?: return Failure(SyncProblem.UNEXPECTED_ANSWER)
        learnTime(body, reply)
        val lan = lanAddress(body.opt("lanUrl") as? String)
        val isApplied = links.whileCurrent(link, { it.copy(lan = lan) }) {
            store.update { it.receiving(received, phone.now()) }
            etag = reply.etag
            current.value = current.value.copy(misunderstood = received.problems)
        }
        if (isApplied) phone.rulesChanged()
        return null
    }

    private fun learnTime(body: JSONObject, reply: Reply.Success) {
        val serverMillis = body.opt("serverTime") as? Long ?: return
        if (serverMillis > EARLIEST_BELIEVABLE_MILLIS) phone.learnTime(ClockAnchor(serverMillis, reply.elapsedMillis))
    }

    private class Failure(val problem: SyncProblem, val retryAfter: Duration? = null)

    private companion object {
        const val TOO_MANY_REQUESTS = 429
        const val EARLIEST_BELIEVABLE_MILLIS = 1_767_225_600_000L
    }
}
