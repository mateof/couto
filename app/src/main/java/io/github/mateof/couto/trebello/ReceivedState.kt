package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.PanelOrder
import io.github.mateof.couto.data.RULES_LOST_LOCK_ID
import io.github.mateof.couto.data.RequestStatus
import io.github.mateof.couto.data.TimeRequest
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.Tracking
import io.github.mateof.couto.engine.usualTrackInterval
import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

private const val DEVICES = "dispositivos"
private const val RULES = "reglas"
private val validSeconds = 60L..86_400L
private val laterOrders = setOf("desinstalar")
private val trackSeconds = 30L..3_600L
private const val LONGEST_MESSAGE = 200
private const val LONGEST_PHONE = 20
private val phoneNumber = Regex("[0-9+() -]*[0-9][0-9+() -]*")
private val requestLifetime = Duration.ofDays(2)
private val requestMinutes = 1L..1440L
private val answers = mapOf(
    "pendiente" to RequestStatus.PENDING,
    "aprobada" to RequestStatus.APPROVED,
    "rechazada" to RequestStatus.REJECTED,
)

data class ReceivedRules(val rules: RuleSet, val versions: Map<String, Long>)

data class ReceivedRequests(
    val ids: Set<String>,
    val grants: List<TimeGrant>,
    val fromPhone: List<TimeRequest>,
    val isComplete: Boolean,
)

enum class OrderType(val key: String, val lifetime: Duration) {
    RING("sonar", Duration.ofMinutes(10)),
    REPORT("informar", Duration.ofMinutes(10)),
    LOCATE("ubicar", Duration.ofMinutes(10)),
    RELEASE("liberar", Duration.ofDays(1)),
    UPDATE("actualizar", Duration.ofDays(1)),
}

data class ReceivedOrder(
    val id: String,
    val version: Long,
    val type: OrderType,
    val askedAt: Instant,
    val createdAt: Instant,
    val validity: Duration,
    val isNew: Boolean,
) {
    val expiresAt: Instant
        get() = createdAt + minOf(validity, type.lifetime)
}

data class ReceivedOrders(val orders: List<ReceivedOrder>, val isComplete: Boolean)

data class ReceivedTracking(val tracking: Tracking?)

data class ReceivedLostMode(val lostMode: LostMode?)

data class ReceivedState(
    val rules: ReceivedRules?,
    val order: PanelOrder?,
    val tracking: ReceivedTracking?,
    val lostMode: ReceivedLostMode?,
    val requests: ReceivedRequests?,
    val phoneOrders: ReceivedOrders,
    val problems: List<String>,
)

fun readState(body: JSONObject, deviceId: String): ReceivedState? {
    val collections = body.optJSONObject("collections") ?: return null
    return StateReader(collections, incompleteCollections(body), deviceId).read()
}

fun LocalState.receiving(received: ReceivedState, now: Instant, unsentRequests: Set<Instant>): LocalState =
    withRules(received.rules)
        .withOrder(received.order, now)
        .withTracking(received.tracking)
        .withLostMode(received.lostMode)
        .withRequests(received.requests, now, unsentRequests)

private fun LocalState.withRules(received: ReceivedRules?): LocalState {
    if (received == null) return this
    val updated = copy(rules = received.rules, ruleVersions = received.versions)
    if (!areRulesLost) return updated
    return updated.copy(areRulesLost = false, lock = lock?.takeUnless { it.id == RULES_LOST_LOCK_ID })
}

private fun LocalState.withOrder(order: PanelOrder?, now: Instant): LocalState {
    if (order == null || order == panelOrder) return this
    val isOlderThanLocalLock = lock != null && lockedHereAt != null && order.askedAt?.isBefore(lockedHereAt) == true
    val hasEnded = order.until?.isAfter(now) == false
    val isFirstUnlock = !order.isActive && panelOrder == null
    val seen = copy(panelOrder = order)
    return when {
        isOlderThanLocalLock || isFirstUnlock || (order.isActive && hasEnded) -> seen
        order.isActive -> seen.copy(lock = LockOrder(order.id, order.until), lockedHereAt = null, unlock = unlock.endedByAdmin())
        else -> seen.copy(lock = null, lockedHereAt = null)
    }
}

private fun LocalState.withTracking(received: ReceivedTracking?): LocalState =
    if (received == null) this else copy(tracking = received.tracking)

private fun LocalState.withLostMode(received: ReceivedLostMode?): LocalState =
    if (received == null) this else copy(lostMode = received.lostMode?.takeUnless { it.id in openedLostModes })

private fun LocalState.withRequests(received: ReceivedRequests?, now: Instant, unsent: Set<Instant>): LocalState {
    if (received == null) return this
    val unlisted = if (received.isComplete) emptyList() else grants.filter { it.requestId !in received.ids }
    val listed = received.fromPhone.map { it.askedAt }.toSet()
    val onlyHere = requests.filter {
        it.askedAt !in listed && (it.askedAt in unsent || it.status == RequestStatus.NOT_ACCEPTED || !received.isComplete)
    }
    return copy(
        grants = (unlisted + received.grants).filter { it.at.isAfter(now - requestLifetime) },
        requests = (onlyHere + received.fromPhone)
            .filter { it.askedAt in unsent || (it.answeredAt ?: it.askedAt).isAfter(now - requestLifetime) }
            .sortedBy { it.askedAt },
    )
}

private fun incompleteCollections(body: JSONObject): Set<String> {
    val names = body.opt("truncated") as? JSONArray ?: return emptySet()
    return List(names.length(), names::opt).filterIsInstance<String>().toSet()
}

private class StateReader(
    private val collections: JSONObject,
    private val incomplete: Set<String>,
    private val deviceId: String,
) {
    private val problems = mutableListOf<String>()

    fun read(): ReceivedState {
        val rules = readRules()
        val device = items(DEVICES)?.firstOrNull { it.opt("id") == deviceId }
        if (device == null) problems += DEVICES
        val order = device?.let(::readOrder)
        val tracking = device?.let(::readTracking)
        val lostMode = device?.let(::readLostMode)
        val requests = readRequests()
        val phoneOrders = readPhoneOrders()
        return ReceivedState(rules, order, tracking, lostMode, requests, phoneOrders, problems.distinct())
    }

    private fun readRules(): ReceivedRules? {
        val items = items(RULES)
        if (items == null || RULES in incomplete) {
            problems += RULES
            return null
        }
        var understood = 0
        val received = items.mapNotNull { understand(RULES, it) { item -> item.toReceivedRule(deviceId).also { understood++ } } }
        if (understood == 0 && collections.getJSONArray(RULES).length() > 0) {
            problems += RULES
            return null
        }
        return ReceivedRules(combineRules(received), received.associate { it.id to it.version })
    }

    private fun readOrder(device: JSONObject): PanelOrder? = understand(DEVICES, device) { item ->
        item.section("data").sectionOrNull("bloqueo")?.run {
            PanelOrder(
                id = text("id"),
                isActive = opt("activo") as? Boolean ?: throw Misunderstood("activo"),
                until = momentOrNull("hasta"),
                askedAt = momentOrNull("pedidoEn"),
            )
        }
    }

    private fun readTracking(device: JSONObject): ReceivedTracking? = understand(DEVICES, device) { item ->
        val asked = item.section("data").sectionOrNull("seguimiento") ?: return@understand ReceivedTracking(null)
        val isActive = asked.opt("activo") as? Boolean ?: throw Misunderstood("activo")
        if (!isActive) return@understand ReceivedTracking(null)
        ReceivedTracking(Tracking(asked.text("id"), asked.wholeOrNull("cada", trackSeconds)?.let(Duration::ofSeconds) ?: usualTrackInterval))
    }

    private fun readLostMode(device: JSONObject): ReceivedLostMode? = understand(DEVICES, device) { item ->
        val asked = item.section("data").sectionOrNull("perdido") ?: return@understand ReceivedLostMode(null)
        val isActive = asked.opt("activo") as? Boolean ?: throw Misunderstood("activo")
        if (!isActive) return@understand ReceivedLostMode(null)
        val id = asked.text("id")
        ReceivedLostMode(LostMode(id, understand(DEVICES, device) { asked.message() }, understand(DEVICES, device) { asked.phone() }))
    }

    private fun JSONObject.message(): String? =
        textOrNull("mensaje")?.also { if (it.length > LONGEST_MESSAGE) throw Misunderstood("mensaje") }

    private fun JSONObject.phone(): String? =
        textOrNull("telefono")?.also { if (it.length > LONGEST_PHONE || !phoneNumber.matches(it)) throw Misunderstood("telefono") }

    private fun readRequests(): ReceivedRequests? {
        val items = items(REQUESTS) ?: return null.also { problems += REQUESTS }
        return ReceivedRequests(
            ids = items.mapNotNull { it.opt("id") as? String }.toSet(),
            grants = items.mapNotNull { understand(REQUESTS, it) { item -> item.toTimeGrant() } },
            fromPhone = items.mapNotNull { understand(REQUESTS, it) { item -> item.toTimeRequest() } },
            isComplete = REQUESTS !in incomplete,
        )
    }

    private fun readPhoneOrders(): ReceivedOrders {
        val items = items(ORDERS)
        return ReceivedOrders(
            orders = items.orEmpty().mapNotNull { understand(ORDERS, it) { item -> item.toReceivedOrder() } },
            isComplete = items != null && ORDERS !in incomplete,
        )
    }

    private fun items(collection: String): List<JSONObject>? {
        val array = collections.optJSONArray(collection) ?: return null
        val items = List(array.length(), array::opt)
        if (items.any { it !is JSONObject }) problems += collection
        return items.filterIsInstance<JSONObject>()
    }

    private fun <T : Any> understand(collection: String, item: JSONObject, read: (JSONObject) -> T?): T? = try {
        read(item)
    } catch (error: Misunderstood) {
        problems += "$collection/${item.opt("id")}: ${error.field}"
        null
    }

    private fun JSONObject.toReceivedOrder(): ReceivedOrder? {
        val data = section("data")
        if (data.text("tipo") in laterOrders) return null
        return ReceivedOrder(
            id = text("id"),
            version = wholeOrNull("version") ?: throw Misunderstood("version"),
            type = data.choice("tipo", OrderType.entries.associateBy { it.key }),
            askedAt = data.momentOrNull("pedidaEn") ?: throw Misunderstood("pedidaEn"),
            createdAt = momentOrNull("updatedAt") ?: throw Misunderstood("updatedAt"),
            validity = Duration.ofSeconds(data.wholeOrNull("vigencia", validSeconds) ?: throw Misunderstood("vigencia")),
            isNew = data.choice("estado", mapOf("creada" to true, "enviada" to false)),
        )
    }

    private fun JSONObject.toTimeRequest(): TimeRequest? {
        val data = section("data")
        if (data.textOrNull("origen") == "panel") return null
        return TimeRequest(
            askedAt = data.momentOrNull("pedidaEn") ?: throw Misunderstood("pedidaEn"),
            app = data.textOrNull("paquete"),
            minutes = data.wholeOrNull("minutos", requestMinutes)?.toInt() ?: throw Misunderstood("minutos"),
            status = data.choice("estado", answers),
            grantedMinutes = data.wholeOrNull("concedidos", requestMinutes)?.toInt(),
            answeredAt = data.momentOrNull("contestadaEn"),
        )
    }

    private fun JSONObject.toTimeGrant(): TimeGrant? {
        val data = section("data")
        if (data.text("estado") != "aprobada") return null
        return TimeGrant(
            requestId = text("id"),
            at = data.momentOrNull("contestadaEn") ?: throw Misunderstood("contestadaEn"),
            app = data.textOrNull("concedidoPaquete"),
            amount = Duration.ofMinutes(data.wholeOrNull("concedidos", requestMinutes) ?: throw Misunderstood("concedidos")),
        )
    }
}
