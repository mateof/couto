package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.RequestStatus
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.location.TrackLog
import java.time.Duration
import java.time.Instant
import org.json.JSONObject

private const val BAD_REQUEST = 400
private const val FORBIDDEN = 403
private const val NOT_FOUND = 404
private const val TOO_LARGE = 413
private const val MOST_BATCHES = 4
private val usualPause = Duration.ofMinutes(1)

class Uploader(
    private val links: LinkStore,
    private val outbox: Outbox,
    private val store: StateStore,
    private val api: DeviceApi,
    private val orders: OrderRunner,
    private val track: TrackLog,
) {
    fun deliver(link: Link, token: String, orderId: String): Failure? {
        val answer = outbox.waiting.find { it.collection == ORDERS && it.key == orderId } ?: return upload(link, token)
        return send(link, token, listOf(answer)) ?: upload(link, token)
    }

    fun upload(link: Link, token: String): Failure? {
        repeat(MOST_BATCHES) {
            val batch = outbox.nextBatch(first = unsentKey(), last = track.waiting())
            if (batch.isEmpty() || links.link.value?.isRevoked != false) return null
            send(link, token, batch)?.let { return it }
        }
        return null
    }

    private fun unsentKey(): Outgoing? {
        if (links.link.value?.isUnlockKeySent != false) return null
        return links.unlockKey()?.let { Outgoing(KEYS, LATEST, JSONObject().put("clave", it.toHex()).toString()) }
    }

    private fun send(link: Link, token: String, batch: List<Outgoing>): Failure? =
        when (val reply = api.batch(link.servers, token, batchBody(batch))) {
            is Reply.Success -> settle(link, batch, reply.body)
            Reply.Revoked -> null.also { links.revoke(link) }
            Reply.NoConnection -> Failure(SyncProblem.NO_CONNECTION)
            Reply.Unchanged -> Failure(SyncProblem.UNEXPECTED_ANSWER)
            is Reply.Refused ->
                if (reply.status == BAD_REQUEST || reply.status == TOO_LARGE) isolate(link, token, batch, reply.error) else Failure(SyncProblem.REFUSED, reply.retryAfter)
            is Reply.Unexpected ->
                if (reply.status == TOO_LARGE) isolate(link, token, batch, "too_large") else Failure(SyncProblem.UNEXPECTED_ANSWER, reply.retryAfter)
        }

    private fun isolate(link: Link, token: String, batch: List<Outgoing>, error: String): Failure? {
        if (batch.size == 1) {
            finish(link, sent = emptyMap(), refused = mapOf(batch.single() to error))
            return null
        }
        val half = (batch.size + 1) / 2
        return send(link, token, batch.take(half)) ?: send(link, token, batch.drop(half))
    }

    private fun settle(link: Link, batch: List<Outgoing>, body: JSONObject?): Failure? {
        val results = body?.optJSONArray("results")?.let { List(it.length(), it::optJSONObject) }
        if (results?.size != batch.size) return Failure(SyncProblem.UNEXPECTED_ANSWER)
        val sent = mutableMapOf<Outgoing, Long?>()
        val refused = mutableMapOf<Outgoing, String>()
        var isRevoked = false
        batch.zip(results).forEach { (outgoing, result) ->
            val error = result?.opt("error") as? String
            when {
                result?.opt("ok") == true -> sent[outgoing] = (result.opt("version") as? Number)?.toLong()
                error == "device_revoked" -> isRevoked = true
                error != null && isFinal(outgoing, result.opt("status")) -> refused[outgoing] = error
                else -> outbox.pause(outgoing.collection, askedWait(result) ?: usualPause)
            }
        }
        finish(link, sent, refused)
        if (isRevoked) links.revoke(link)
        return null
    }

    private fun isFinal(outgoing: Outgoing, status: Any?) =
        status == BAD_REQUEST || status == FORBIDDEN || (status == NOT_FOUND && outgoing.collection == ORDERS)

    private fun askedWait(result: JSONObject?): Duration? =
        (result?.optJSONObject("details")?.opt("retryAfterSeconds") as? Number)?.toLong()?.let(Duration::ofSeconds)

    private fun finish(link: Link, sent: Map<Outgoing, Long?>, refused: Map<Outgoing, String>) {
        links.whileCurrent(link, { it }) { record(link, sent, refused) }
    }

    private fun record(link: Link, sent: Map<Outgoing, Long?>, refused: Map<Outgoing, String>) {
        outbox.settle(sent.keys, refused)
        orders.delivered(
            versions = sent.filterKeys { it.collection == ORDERS }.entries.associate { it.key.key to (it.value ?: Long.MAX_VALUE) },
            refused = refused.keys.filter { it.collection == ORDERS }.map { it.key }.toSet(),
        )
        val settledTrack = (sent.keys + refused.keys).filter { it.collection == TRACK }
        track.settle(settledTrack)
        if (settledTrack.isNotEmpty()) outbox.pause(TRACK, usualPause)
        if (sent.keys.any { it.collection == KEYS }) links.unlockKeySent(link)
        if (refused.keys.any { it.collection == KEYS }) outbox.pause(KEYS, Duration.ofHours(1))
        val refusedRequests = refused.keys.filter { it.collection == REQUESTS }.map { it.askedAt() }.toSet()
        if (refusedRequests.isEmpty()) return
        store.update { state ->
            state.copy(requests = state.requests.map { if (it.askedAt in refusedRequests) it.copy(status = RequestStatus.NOT_ACCEPTED) else it })
        }
    }
}

fun Outgoing.askedAt(): Instant = Instant.ofEpochMilli(JSONObject(data).getLong("pedidaEn"))
