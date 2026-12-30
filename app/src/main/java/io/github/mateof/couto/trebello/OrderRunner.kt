package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.objects
import io.github.mateof.couto.data.valueOrNull
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject

private const val MOST_RECORDS = 500
private val longestTrip = Duration.ofMinutes(10)

private data class OrderRecord(val id: String, val answer: String? = null)

private class AcceptedOrder(val link: Link, val order: ReceivedOrder, val deadlineMillis: Long)

class OrderRunner(
    storage: Storage,
    private val links: LinkStore,
    private val outbox: Outbox,
    private val reports: Reports,
    private val phone: PhoneSide,
    private val elapsedMillis: () -> Long,
) {
    private val file = storage.file("orders.json", Format(List<OrderRecord>::toJson, JSONObject::toRecords))
    private var records = file.read().valueOrNull().orEmpty()
    private var accepted = emptyList<AcceptedOrder>()
    private val ready = Channel<AcceptedOrder>(Channel.UNLIMITED)

    init {
        records.filter { it.answer == null }.forEach { finish(it.id, failed("interrumpida")) }
    }

    fun receive(link: Link, orders: List<ReceivedOrder>, now: Instant) = orders.sortedBy { it.createdAt }.forEach { order ->
        val known = find(order.id)
        when {
            known != null -> known.answer?.let { send(order.id, it) }
            !order.isNew -> finish(order.id, failed("interrumpida"))
            Duration.between(order.askedAt, order.createdAt) > longestTrip -> finish(order.id, failed("retrasada"))
            !now.isBefore(order.expiresAt) -> finish(order.id, expired())
            !keep(OrderRecord(order.id)) -> finish(order.id, failed("sin_guardar"))
            else -> accept(AcceptedOrder(link, order, elapsedMillis() + Duration.between(now, order.expiresAt).toMillis()))
        }
    }

    @Synchronized
    fun startDelivered() {
        val unsent = outbox.waiting.filter { it.collection == ORDERS }.map { it.key }.toSet()
        val (waiting, delivered) = accepted.partition { it.order.id in unsent }
        accepted = waiting
        delivered.forEach(ready::trySend)
    }

    suspend fun run(onAnswered: () -> Unit, deliver: suspend (Link) -> Unit) {
        for (next in ready) {
            val answer = answerTo(next, deliver) ?: continue
            if (find(next.order.id) == null) continue
            finish(next.order.id, answer)
            onAnswered()
        }
    }

    @Synchronized
    fun clear() {
        accepted = emptyList()
        records = emptyList()
        file.delete()
    }

    private suspend fun answerTo(next: AcceptedOrder, deliver: suspend (Link) -> Unit): JSONObject? = when {
        !isWanted(next) -> failed("interrumpida")
        elapsedMillis() >= next.deadlineMillis -> expired()
        else -> try {
            phone.keepAwake().use { execute(next, deliver) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: RuntimeException) {
            phone.reportFailure(error)
            failed("fallo")
        }
    }

    private suspend fun execute(next: AcceptedOrder, deliver: suspend (Link) -> Unit): JSONObject? {
        val problem = when (next.order.type) {
            OrderType.RING -> phone.ring()
            OrderType.REPORT -> phone.refreshReport()
            OrderType.RELEASE -> {
                val isStarted = phone.release { problem ->
                    finish(next.order.id, answer(problem))
                    deliver(next.link)
                }
                return if (isStarted) null else failed("en_curso")
            }
        }
        links.whileCurrent(next.link, { it }, reports::renew)
        return answer(problem)
    }

    private fun isWanted(next: AcceptedOrder): Boolean {
        val isRefused = outbox.refusals.value.any { it.collection == ORDERS && it.key == next.order.id }
        return !isRefused && find(next.order.id) == OrderRecord(next.order.id) && links.whileCurrent(next.link, { it }) {}
    }

    private fun accept(order: AcceptedOrder) {
        synchronized(this) { accepted += order }
        send(order.order.id, JSONObject().put("estado", "enviada").toString())
    }

    private fun finish(id: String, answer: JSONObject) {
        keep(OrderRecord(id, answer.toString()))
        send(id, answer.toString())
    }

    private fun send(id: String, answer: String) {
        links.whileLinked { outbox.put(ORDERS, id, JSONObject(answer)) }
    }

    @Synchronized
    private fun find(id: String) = records.find { it.id == id }

    @Synchronized
    private fun keep(record: OrderRecord): Boolean {
        records = (records.filterNot { it.id == record.id } + record).takeLast(MOST_RECORDS)
        return file.save(records)
    }

    private fun answer(problem: String?) =
        if (problem == null) JSONObject().put("estado", "confirmada").put("hechaEn", phone.now().toEpochMilli()) else failed(problem)

    private fun failed(problem: String) = JSONObject().put("estado", "fallida").put("error", problem)

    private fun expired() = JSONObject().put("estado", "caducada")
}

private fun List<OrderRecord>.toJson() = JSONObject().put("orders", JSONArray(map { JSONObject().put("id", it.id).put("answer", it.answer) }))

private fun JSONObject.toRecords() = objects("orders").map { OrderRecord(it.getString("id"), it.getOrNull("answer", JSONObject::getString)) }
