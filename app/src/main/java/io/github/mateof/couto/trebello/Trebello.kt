package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.TimeRequest
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.Tracking
import io.github.mateof.couto.location.Located
import io.github.mateof.couto.location.TrackLog
import io.github.mateof.couto.security.UnlockKey
import java.io.Closeable
import java.security.GeneralSecurityException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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

class Failure(val problem: SyncProblem, val retryAfter: Duration? = null)

interface PhoneSide {
    val isInteractive: Boolean

    val installedVersion: Long

    fun now(): Instant

    fun describe(): PhoneDescription

    fun learnTime(anchor: ClockAnchor)

    fun wakeIn(waitMillis: Long?)

    fun rulesChanged()

    fun report(): PhoneReport?

    fun installedApps(): List<InstalledApp>

    fun appName(app: String): String

    fun keepAwake(): Closeable

    suspend fun ring(): String?

    suspend fun refreshReport(): String?

    suspend fun locate(lastRecorded: () -> Position?): Located

    suspend fun update(): String?

    suspend fun release(onFinished: suspend (problem: String?) -> Unit): Boolean

    fun reportFailure(error: Exception)
}

class Trebello(
    private val links: LinkStore,
    private val store: StateStore,
    private val api: DeviceApi,
    private val plan: SyncPlan,
    private val phone: PhoneSide,
    private val outbox: Outbox,
    private val reports: Reports,
    private val events: EventStream,
    private val orders: OrderRunner,
    private val track: TrackLog,
) {
    private val uploader = Uploader(links, outbox, store, api, orders, track)
    private val turn = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val current = MutableStateFlow(SyncStatus())

    @Volatile
    private var etag: String? = null

    init {
        links.onRevoked = {
            forgetPositions()
            endLostMode()
            phone.rulesChanged()
        }
    }

    val link: StateFlow<Link?> = links.link
    val status: StateFlow<SyncStatus> = current.asStateFlow()
    val refusals: StateFlow<List<Refusal>> = outbox.refusals

    suspend fun run(): Unit = coroutineScope {
        launch { events.run(::followed, ::syncSoon) }
        launch { orders.run(::sendSoon, ::deliverAnswer) }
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

    fun networkChanged() = events.networkChanged()

    fun networkValidated() {
        if (!events.isOpen) syncSoon()
    }

    fun screenTurnedOff() {
        plan.sleep()
        wake.trySend(Unit)
    }

    fun phoneChanged() {
        if (link.value?.isRevoked == false && reports.hasNews()) sendSoon()
    }

    fun noticed(notice: Notice) {
        val data = noticeData(notice, phone::appName) ?: return
        if (links.whileLinked { outbox.put(NOTICES, notice.id, data) }) sendSoon()
    }

    fun dayEnded(usage: DailyUsage) {
        links.whileLinked { outbox.put(USAGE, usage.day.toString(), usageData(usage)) }
    }

    fun askForTime(app: String?, minutes: Int) {
        val askedAt = phone.now().truncatedTo(ChronoUnit.MILLIS)
        val isAsked = links.whileLinked {
            outbox.put(REQUESTS, UUID.randomUUID().toString(), requestData(app, app?.let(phone::appName), minutes, askedAt))
            store.update { it.copy(requests = it.requests + TimeRequest(askedAt, app, minutes)) }
        }
        if (isAsked) sendSoon()
    }

    fun trackingInEffect(): Tracking? {
        val isLinked = link.value?.isRevoked == false
        if (isLinked) {
            forgetOldPositions()
        } else {
            forgetPositions()
            endLostMode()
        }
        return store.state.value.trackingInForce.takeIf { isLinked }
    }

    fun moved(position: Position, tracking: Tracking) {
        var isCurrent = false
        links.whileNotRevoked {
            isCurrent = store.state.value.trackingInForce == tracking
            if (isCurrent) track.add(position)
        }
        if (!isCurrent) return
        plan.askNowUnlessFailing()
        wake.trySend(Unit)
    }

    fun unlockKey(): UnlockKey? = links.unlockKey()

    suspend fun syncIfDue() {
        syncOnce()
        wake.trySend(Unit)
    }

    suspend fun pair(server: ServerAddress, code: String): PairResult = withContext(Dispatchers.IO) {
        val startedIn = links.generation
        when (val reply = api.pair(server, code, phone.describe())) {
            is Reply.Success -> finishPairing(startedIn, server, reply)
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
        forgetReported()
        etag = null
        current.value = SyncStatus()
        phone.rulesChanged()
        wake.trySend(Unit)
    }

    private fun sendSoon() {
        plan.askNow(isToRead = false)
        wake.trySend(Unit)
    }

    private fun followed(isFollowing: Boolean) {
        plan.follow(isFollowing, phone.isInteractive)
        wake.trySend(Unit)
    }

    private suspend fun deliverAnswer(link: Link, orderId: String) {
        val delivery = CoroutineScope(Dispatchers.IO).launch {
            try {
                turn.withLock { links.token(link)?.let { uploader.deliver(link, it, orderId) } }
            } catch (error: RuntimeException) {
                phone.reportFailure(error)
            }
        }
        withTimeoutOrNull(LONGEST_DELIVERY_MILLIS) { delivery.join() }
    }

    private fun forgetPositions() {
        track.clear()
        orders.forgetUnsent()
    }

    private fun endLostMode() {
        store.update { it.copy(lostMode = null) }
    }

    private fun forgetOldPositions() {
        track.forgetOld(phone.now())
        orders.forgetOldPositions(phone.now())
    }

    private fun forgetReported() {
        orders.clear()
        outbox.clear()
        track.clear()
        reports.startAgain()
        store.update { it.copy(requests = emptyList(), ruleVersions = emptyMap(), lockReply = null, tracking = null, lostMode = null) }
    }

    private fun canSync() = link.value?.isRevoked == false && store.state.value.isSetUp

    private suspend fun syncOnce() = withContext(Dispatchers.IO) {
        turn.withLock {
            val link = link.value
            if (link != null && canSync() && plan.waitMillis == 0L) phone.keepAwake().use { sync(link) }
        }
    }

    private suspend fun finishPairing(startedIn: Int, server: ServerAddress, reply: Reply.Success): PairResult {
        val body = reply.body ?: return PairResult.UNEXPECTED_ANSWER
        try {
            val token = body.text("token")
            val isCreated = turn.withLock {
                val previous = link.value
                links.create(
                    startedIn = startedIn,
                    server = server,
                    lan = lanAddress(body.textOrNull("lanUrl")),
                    deviceId = body.section("device").text("id"),
                    appName = body.section("app").text("name"),
                    token = token,
                ) {
                    if (previous == null || link.value?.isSamePhoneAs(previous) != true) forgetReported() else reports.startAgain()
                    etag = null
                    current.value = SyncStatus()
                }
            }
            if (!isCreated) {
                CoroutineScope(Dispatchers.IO).launch { api.unpair(listOf(server), token) }
                return PairResult.NOT_SAVED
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
        orders.startReady()
        events.checkConnection()
        if (!canSync()) return
        if (failure == null) {
            plan.succeeded(phone.isInteractive, outbox.waitMillis(if (track.hasWaiting) setOf(TRACK) else emptySet()))
            current.value = current.value.copy(lastSync = phone.now(), problem = null)
        } else {
            plan.failed(phone.isInteractive, failure.retryAfter)
            current.value = current.value.copy(problem = failure.problem)
        }
    }

    private fun exchange(link: Link): Failure? {
        val token = links.token(link) ?: return Failure(SyncProblem.TOKEN_LOST)
        val failure = if (plan.takeReading(phone.isInteractive)) download(link, token) else null
        if (failure != null) return failure
        val wasReadingNeeded = orders.needsReading
        return upload(link, token).also { if (orders.needsReading && !wasReadingNeeded) plan.askNow() }
    }

    private fun upload(link: Link, token: String): Failure? {
        try {
            links.createUnlockKeyIfMissing(link)
        } catch (error: GeneralSecurityException) {
            phone.reportFailure(error)
        }
        links.whileCurrent(link, { it }, reports::collect)
        return uploader.upload(link, token)
    }

    private fun download(link: Link, token: String): Failure? =
        when (val reply = api.state(link.servers, token, etag.takeUnless { orders.needsReading })) {
            is Reply.Success -> receive(link, reply)
            Reply.Unchanged -> null
            Reply.Revoked -> null.also { links.revoke(link) }
            Reply.NoConnection -> Failure(SyncProblem.NO_CONNECTION)
            is Reply.Refused -> Failure(SyncProblem.REFUSED, reply.retryAfter)
            is Reply.Unexpected -> Failure(SyncProblem.UNEXPECTED_ANSWER, reply.retryAfter)
        }

    private fun receive(link: Link, reply: Reply.Success): Failure? {
        val body = reply.body
        val received = body?.let { readState(it, link.deviceId) } ?: return Failure(SyncProblem.UNEXPECTED_ANSWER)
        val serverTime = learnTime(body, reply)
        val lan = lanAddress(body.opt("lanUrl") as? String)
        val isApplied = links.whileCurrent(link, { it.copy(lan = lan) }) {
            val unsent = outbox.waiting.filter { it.collection == REQUESTS }.map { it.askedAt() }.toSet()
            store.update { it.receiving(received, phone.now(), unsent) }
            if (serverTime != null) orders.receive(link, received.phoneOrders, serverTime)
            etag = reply.etag
            current.value = current.value.copy(misunderstood = received.problems)
        }
        if (isApplied) phone.rulesChanged()
        return null
    }

    private fun learnTime(body: JSONObject, reply: Reply.Success): Instant? {
        val serverMillis = (body.opt("serverTime") as? Long)?.takeIf { it > EARLIEST_BELIEVABLE_MILLIS } ?: return null
        phone.learnTime(ClockAnchor(serverMillis, reply.elapsedMillis))
        return Instant.ofEpochMilli(serverMillis)
    }

    private companion object {
        const val TOO_MANY_REQUESTS = 429
        const val LONGEST_DELIVERY_MILLIS = 10_000L
        const val EARLIEST_BELIEVABLE_MILLIS = 1_767_225_600_000L
    }
}
