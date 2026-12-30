package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.PanelOrder
import io.github.mateof.couto.data.RULES_LOST_LOCK_ID
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.TimeGrant
import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

private const val DEVICES = "dispositivos"
private const val RULES = "reglas"
private const val REQUESTS = "solicitudes"
private val grantLifetime = Duration.ofDays(2)
private val grantMinutes = 1L..1440L

data class ReceivedRequests(val ids: Set<String>, val grants: List<TimeGrant>, val isComplete: Boolean)

data class ReceivedState(
    val rules: RuleSet?,
    val order: PanelOrder?,
    val requests: ReceivedRequests?,
    val problems: List<String>,
)

fun readState(body: JSONObject, deviceId: String): ReceivedState? {
    val collections = body.optJSONObject("collections") ?: return null
    return StateReader(collections, incompleteCollections(body), deviceId).read()
}

fun LocalState.receiving(received: ReceivedState, now: Instant): LocalState =
    withRules(received.rules).withOrder(received.order, now).withRequests(received.requests, now)

private fun LocalState.withRules(received: RuleSet?): LocalState = when {
    received == null -> this
    areRulesLost -> copy(rules = received, areRulesLost = false, lock = lock?.takeUnless { it.id == RULES_LOST_LOCK_ID })
    else -> copy(rules = received)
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

private fun LocalState.withRequests(received: ReceivedRequests?, now: Instant): LocalState {
    if (received == null) return this
    val unlisted = if (received.isComplete) emptyList() else grants.filter { it.requestId !in received.ids }
    return copy(grants = (unlisted + received.grants).filter { it.at.isAfter(now - grantLifetime) })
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
        val order = readOrder()
        val requests = readRequests()
        return ReceivedState(rules, order, requests, problems)
    }

    private fun readRules(): RuleSet? {
        val items = items(RULES)
        if (items == null || RULES in incomplete) {
            problems += RULES
            return null
        }
        return combineRules(items.mapNotNull { understand(RULES, it) { item -> item.toReceivedRule(deviceId) } })
    }

    private fun readOrder(): PanelOrder? {
        val device = items(DEVICES)?.firstOrNull { it.opt("id") == deviceId } ?: return null.also { problems += DEVICES }
        return understand(DEVICES, device) { item ->
            item.section("data").sectionOrNull("bloqueo")?.run {
                PanelOrder(
                    id = text("id"),
                    isActive = opt("activo") as? Boolean ?: throw Misunderstood("activo"),
                    until = momentOrNull("hasta"),
                    askedAt = momentOrNull("pedidoEn"),
                )
            }
        }
    }

    private fun readRequests(): ReceivedRequests? {
        val items = items(REQUESTS) ?: return null.also { problems += REQUESTS }
        return ReceivedRequests(
            ids = items.mapNotNull { it.opt("id") as? String }.toSet(),
            grants = items.mapNotNull { understand(REQUESTS, it) { item -> item.toTimeGrant() } },
            isComplete = REQUESTS !in incomplete,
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

    private fun JSONObject.toTimeGrant(): TimeGrant? {
        val data = section("data")
        if (data.text("estado") != "aprobada") return null
        return TimeGrant(
            requestId = text("id"),
            at = data.momentOrNull("contestadaEn") ?: throw Misunderstood("contestadaEn"),
            app = data.textOrNull("concedidoPaquete"),
            amount = Duration.ofMinutes(data.wholeOrNull("concedidos", grantMinutes) ?: throw Misunderstood("concedidos")),
        )
    }
}
