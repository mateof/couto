package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.objects
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.location.Located
import io.github.mateof.couto.location.TrackLog
import io.github.mateof.couto.location.toPanelJson
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject

private const val MOST_RECORDS = 500
private const val RESULT = "resultado"
private val positionsAreKept = Duration.ofDays(7)
private val longestTrip = Duration.ofMinutes(10)

private data class OrderRecord(val id: String, val answer: String? = null, val updatingFrom: Long? = null, val updatingSince: Long? = null)

private data class AcceptedOrder(
    val link: Link,
    val order: ReceivedOrder,
    val deadlineMillis: Long,
    val deliveredVersion: Long? = null,
    val isStillWanted: Boolean = false,
) {
    val needsReading: Boolean
        get() = order.type == OrderType.RELEASE && deliveredVersion != null && !isStillWanted

    val isReady: Boolean
        get() = deliveredVersion != null && !needsReading
}

class OrderRunner(
    storage: Storage,
    private val links: LinkStore,
    private val outbox: Outbox,
    private val reports: Reports,
    private val phone: PhoneSide,
    private val track: TrackLog,
    private val elapsedMillis: () -> Long,
) {
    private val file = storage.file("orders.json", Format(List<OrderRecord>::toJson, JSONObject::toRecords))
    private var records = file.read().valueOrNull().orEmpty()
    private var accepted = emptyList<AcceptedOrder>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val updateTurn = Mutex()

    val needsReading: Boolean
        @Synchronized get() = accepted.any { it.needsReading }

    init {
        records.filter { it.answer == null }.forEach { if (it.isUpdated()) finish(it.id, updated(it)) else abandon(it.id) }
    }

    fun receive(link: Link, received: ReceivedOrders, now: Instant) {
        if (received.isComplete) withdrawAllBut(received.orders.map { it.id }.toSet())
        received.orders.sortedBy { it.createdAt }.forEach { receive(link, it, now) }
    }

    private fun receive(link: Link, order: ReceivedOrder, now: Instant) {
        val known = find(order.id)
        when {
            known != null -> if (known.answer == null) refresh(order, now) else send(order.id, known.answer)
            !order.isNew -> finish(order.id, failed("interrumpida"))
            Duration.between(order.askedAt, order.createdAt) > longestTrip -> finish(order.id, failed("retrasada"))
            !now.isBefore(order.expiresAt) -> finish(order.id, expired())
            !keep(OrderRecord(order.id)) -> finish(order.id, failed("sin_guardar"))
            else -> accept(AcceptedOrder(link, order, deadline(order, now)))
        }
    }

    fun delivered(versions: Map<String, Long>, refused: Set<String>) {
        val sent = synchronized(this) { accepted.filter { it.order.id in versions && it.deliveredVersion == null } }
        sent.forEach { delivery ->
            val version = versions.getValue(delivery.order.id)
            if (version > delivery.order.version + 1) {
                drop(delivery.order.id)
                finish(delivery.order.id, expired())
            } else {
                change(delivery.order.id) { it.copy(deliveredVersion = version) }
            }
        }
        synchronized(this) { accepted.map { it.order.id }.filter { it in refused } }.forEach(::abandon)
        (versions.keys + refused).mapNotNull(::find).forEach(::forgetResult)
    }

    fun startReady() {
        val expired = synchronized(this) { accepted.filter { elapsedMillis() >= it.deadlineMillis } }
        expired.forEach {
            drop(it.order.id)
            finish(it.order.id, expired())
        }
        wake.trySend(Unit)
    }

    suspend fun run(onAnswered: () -> Unit, deliver: suspend (Link, orderId: String) -> Unit): Unit = coroutineScope {
        while (true) {
            val next = takeReady()
            when {
                next == null -> wake.receive()
                next.order.type == OrderType.UPDATE -> launch { carryOut(next, onAnswered, deliver) }
                else -> carryOut(next, onAnswered, deliver)
            }
        }
    }

    private suspend fun carryOut(next: AcceptedOrder, onAnswered: () -> Unit, deliver: suspend (Link, orderId: String) -> Unit) {
        val answer = answerTo(next, deliver) ?: return
        if (find(next.order.id) == null) return
        if (!links.whileCurrent(next.link, { it }) { finish(next.order.id, answer) }) {
            finish(next.order.id, if (answer.has(RESULT)) failed("interrumpida") else answer)
        }
        onAnswered()
    }

    @Synchronized
    fun clear() {
        accepted = emptyList()
        records = emptyList()
        file.delete()
    }

    fun forgetUnsent() {
        synchronized(this) { accepted.map { it.order.id } }.forEach(::abandon)
        val positions = unsentPositions()
        positions.forEach { keep(OrderRecord(it.id, failed("interrumpida").toString())) }
        outbox.waiting.filter { it.collection == ORDERS }.forEach { outbox.remove(ORDERS, it.key) }
        if (positions.isNotEmpty()) outbox.eraseOlder()
    }

    fun forgetOldPositions(now: Instant) {
        val old = unsentPositions().filter { Instant.ofEpochMilli(JSONObject(it.answer.orEmpty()).getLong("hechaEn")).isBefore(now - positionsAreKept) }
        old.forEach { finish(it.id, failed("interrumpida")) }
        if (old.isNotEmpty()) outbox.eraseOlder()
    }

    private suspend fun answerTo(next: AcceptedOrder, deliver: suspend (Link, orderId: String) -> Unit): JSONObject? = when {
        !links.whileCurrent(next.link, { it }) {} -> failed("interrumpida")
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

    private suspend fun execute(next: AcceptedOrder, deliver: suspend (Link, orderId: String) -> Unit): JSONObject? {
        val problem = when (next.order.type) {
            OrderType.RING -> phone.ring()
            OrderType.REPORT -> phone.refreshReport()
            OrderType.LOCATE -> return locate(next)
            OrderType.UPDATE -> return update(next)
            OrderType.RELEASE -> {
                val isStarted = phone.release { problem ->
                    finish(next.order.id, answer(problem))
                    deliver(next.link, next.order.id)
                }
                return if (isStarted) null else failed("en_curso")
            }
        }
        links.whileCurrent(next.link, { it }, reports::renew)
        return answer(problem)
    }

    private suspend fun update(next: AcceptedOrder): JSONObject {
        if (!updateTurn.tryLock()) return failed("en_curso")
        try {
            var isSaved = false
            links.whileCurrent(next.link, { it }) { isSaved = keep(OrderRecord(next.order.id, updatingFrom = phone.installedVersion, updatingSince = phone.now().toEpochMilli())) }
            return if (isSaved) answer(phone.update()) else failed("sin_guardar")
        } finally {
            updateTurn.unlock()
        }
    }

    private suspend fun locate(next: AcceptedOrder): JSONObject = when (val located = phone.locate(track::last)) {
        is Located.NotFound -> failed(located.problem)
        is Located.Found -> {
            if (located.isFresh) links.whileCurrent(next.link, { it }) { track.add(located.position) }
            answer(problem = null).put(RESULT, located.position.toPanelJson().put("reciente", located.isFresh))
        }
    }

    private fun forgetResult(record: OrderRecord) {
        val answer = record.answer?.let(::JSONObject)?.takeIf { it.has(RESULT) } ?: return
        answer.remove(RESULT)
        keep(record.copy(answer = answer.toString()))
        outbox.eraseOlder()
    }

    private fun withdrawAllBut(listed: Set<String>) {
        synchronized(this) {
            val withdrawn = accepted.map { it.order.id }.filter { it !in listed }.toSet()
            accepted = accepted.filter { it.order.id !in withdrawn }
            records = records.filter { it.id !in withdrawn }
            if (withdrawn.isNotEmpty()) file.save(records)
        }
        outbox.waiting.filter { it.collection == ORDERS && it.key !in listed && JSONObject(it.data).getString("estado") != "confirmada" }
            .forEach { outbox.remove(ORDERS, it.key) }
    }

    private fun refresh(order: ReceivedOrder, now: Instant) = change(order.id) {
        val isStillWanted = it.isStillWanted || it.deliveredVersion?.let { version -> order.version >= version } == true
        it.copy(order = order, deadlineMillis = minOf(it.deadlineMillis, deadline(order, now)), isStillWanted = isStillWanted)
    }

    private fun deadline(order: ReceivedOrder, now: Instant) = elapsedMillis() + Duration.between(now, order.expiresAt).toMillis()

    private fun abandon(id: String) {
        drop(id)
        keep(OrderRecord(id, failed("interrumpida").toString()))
        outbox.remove(ORDERS, id)
    }

    @Synchronized
    private fun takeReady(): AcceptedOrder? = accepted.firstOrNull { it.isReady }?.also { drop(it.order.id) }

    @Synchronized
    private fun drop(id: String) {
        accepted = accepted.filter { it.order.id != id }
    }

    @Synchronized
    private fun change(id: String, change: (AcceptedOrder) -> AcceptedOrder) {
        accepted = accepted.map { if (it.order.id == id) change(it) else it }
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
        links.whileNotRevoked { outbox.put(ORDERS, id, JSONObject(answer)) }
    }

    @Synchronized
    private fun unsentPositions() = records.filter { it.answer != null && "\"$RESULT\"" in it.answer }

    @Synchronized
    private fun find(id: String) = records.find { it.id == id }

    @Synchronized
    private fun keep(record: OrderRecord): Boolean {
        records = (records.filterNot { it.id == record.id } + record).takeLast(MOST_RECORDS)
        return file.save(records)
    }

    private fun OrderRecord.isUpdated() = updatingFrom != null && phone.installedVersion > updatingFrom

    private fun updated(record: OrderRecord) =
        JSONObject().put("estado", "confirmada").put("hechaEn", maxOf(phone.now().toEpochMilli(), record.updatingSince ?: 0))

    private fun answer(problem: String?) =
        if (problem == null) JSONObject().put("estado", "confirmada").put("hechaEn", phone.now().toEpochMilli()) else failed(problem)

    private fun failed(problem: String) = JSONObject().put("estado", "fallida").put("error", problem)

    private fun expired() = JSONObject().put("estado", "caducada")
}

private fun List<OrderRecord>.toJson() = JSONObject().put("orders", JSONArray(map { JSONObject().put("id", it.id).put("answer", it.answer).put("updatingFrom", it.updatingFrom).put("updatingSince", it.updatingSince) }))

private fun JSONObject.toRecords() = objects("orders").map {
    OrderRecord(
        id = it.getString("id"),
        answer = it.getOrNull("answer", JSONObject::getString),
        updatingFrom = it.getOrNull("updatingFrom", JSONObject::getLong),
        updatingSince = it.getOrNull("updatingSince", JSONObject::getLong),
    )
}
