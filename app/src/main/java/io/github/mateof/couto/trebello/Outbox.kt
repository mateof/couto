package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.objects
import io.github.mateof.couto.data.valueOrNull
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

const val KEYS = "claves"
const val STATUS = "estados"
const val ORDERS = "ordenes"
const val REQUESTS = "solicitudes"
const val NOTICES = "avisos"
const val USAGE = "uso"
const val INVENTORY = "inventarios"
const val TRACK = "ubicaciones"
const val LATEST = "actual"

private const val MOST_OPERATIONS = 25
private const val MOST_BYTES = 64 * 1024
private const val MOST_REFUSALS = 20
private const val SLOT_BYTES = 512 * 1024
private val sendingOrder = listOf(KEYS, STATUS, ORDERS, REQUESTS, NOTICES, USAGE, INVENTORY, TRACK)
private val mostEachMinute = mapOf(ORDERS to 10, REQUESTS to 10, NOTICES to 10)
private val mostWaiting = mapOf(NOTICES to 500, USAGE to 30, REQUESTS to 50)
private val shortestPause = Duration.ofSeconds(1)
private val longestPause = Duration.ofHours(1)

data class Outgoing(val collection: String, val key: String, val data: String) {
    fun toOperation(): JSONObject {
        val operation = if (collection == ORDERS) JSONObject().put("op", "patch").put("id", key) else JSONObject().put("op", "put").put("key", key)
        return operation.put("collection", collection).put("data", JSONObject(data))
    }
}

data class Refusal(val collection: String, val key: String, val error: String)

private data class OutboxContent(val waiting: List<Outgoing> = emptyList(), val refusals: List<Refusal> = emptyList())

class Outbox(storage: Storage, private val elapsedMillis: () -> Long) {
    private val file = storage.overwrittenFile("outbox.json", Format(OutboxContent::toJson, JSONObject::toOutboxContent, listOf(::withoutOrders)), SLOT_BYTES)
    private var content = file.read().valueOrNull() ?: OutboxContent()
    private val pausedUntilMillis = mutableMapOf<String, Long>()
    private val currentRefusals = MutableStateFlow(content.refusals)

    val refusals: StateFlow<List<Refusal>> = currentRefusals.asStateFlow()

    val waiting: List<Outgoing>
        @Synchronized get() = content.waiting

    @Synchronized
    fun put(collection: String, key: String, data: JSONObject) {
        val others = content.waiting.filterNot { it.collection == collection && it.key == key }
        val same = others.filter { it.collection == collection }
        val excess = mostWaiting[collection]?.let { same.dropLast(it - 1) }.orEmpty()
        save(content.copy(waiting = others - excess.toSet() + Outgoing(collection, key, data.toString())))
    }

    @Synchronized
    fun remove(collection: String, key: String) =
        save(content.copy(waiting = content.waiting.filterNot { it.collection == collection && it.key == key }))

    @Synchronized
    fun nextBatch(first: Outgoing?, last: List<Outgoing> = emptyList()): List<Outgoing> {
        val batch = mutableListOf<Outgoing>()
        var bytes = emptyBatchBytes
        (listOfNotNull(first) + content.waiting + last).filterNot { isPaused(it.collection) }.sortedBy { sendingOrder.indexOf(it.collection) }.forEach { next ->
            val size = next.toOperation().toString().encodeToByteArray().size + 1
            val isAllowed = batch.count { it.collection == next.collection } < (mostEachMinute[next.collection] ?: MOST_OPERATIONS)
            val fits = batch.size < MOST_OPERATIONS && (batch.isEmpty() || bytes + size <= MOST_BYTES)
            if (!isAllowed || !fits) return@forEach
            batch += next
            bytes += size
        }
        return batch
    }

    @Synchronized
    fun settle(sent: Collection<Outgoing>, refused: Map<Outgoing, String>) {
        mostEachMinute.forEach { (collection, most) ->
            if (sent.count { it.collection == collection } >= most) pause(collection, Duration.ofMinutes(1))
        }
        val refusals = refused.map { (outgoing, error) -> Refusal(outgoing.collection, outgoing.key, error) }
        save(
            OutboxContent(
                waiting = content.waiting.filterNot { it in sent || it in refused },
                refusals = (content.refusals - refusals.toSet() + refusals).takeLast(MOST_REFUSALS),
            ),
        )
    }

    @Synchronized
    fun pause(collection: String, wait: Duration) {
        pausedUntilMillis[collection] = elapsedMillis() + wait.coerceIn(shortestPause, longestPause).toMillis()
    }

    @Synchronized
    fun waitMillis(alsoWaiting: Set<String> = emptySet()): Long? = (alsoWaiting + content.waiting.map { it.collection })
        .map { ((pausedUntilMillis[it] ?: 0) - elapsedMillis()).coerceAtLeast(0) }
        .minOrNull()

    @Synchronized
    fun eraseOlder() = file.eraseOlder()

    @Synchronized
    fun clear() {
        file.delete()
        content = OutboxContent()
        pausedUntilMillis.clear()
        currentRefusals.value = emptyList()
    }

    private fun isPaused(collection: String) = (pausedUntilMillis[collection] ?: 0) > elapsedMillis()

    private fun save(changed: OutboxContent) {
        if (changed == content) return
        content = changed
        currentRefusals.value = changed.refusals
        file.save(changed)
    }

    private companion object {
        val emptyBatchBytes = batchBody(emptyList()).toString().length
    }
}

fun batchBody(batch: List<Outgoing>): JSONObject = JSONObject().put("ops", JSONArray(batch.map(Outgoing::toOperation)))

private fun OutboxContent.toJson() = JSONObject()
    .put("waiting", JSONArray(waiting.map { JSONObject().put("collection", it.collection).put("key", it.key).put("data", it.data) }))
    .put("refusals", JSONArray(refusals.map { JSONObject().put("collection", it.collection).put("key", it.key).put("error", it.error) }))

private fun withoutOrders(outbox: JSONObject): JSONObject = outbox

private fun JSONObject.toOutboxContent() = OutboxContent(
    waiting = objects("waiting").map { Outgoing(it.getString("collection"), it.getString("key"), it.getString("data")) },
    refusals = objects("refusals").map { Refusal(it.getString("collection"), it.getString("key"), it.getString("error")) },
)
