package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.security.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class Link(
    val server: ServerAddress,
    val lan: ServerAddress?,
    val deviceId: String,
    val appName: String,
    val sealedToken: String?,
) {
    val isRevoked: Boolean
        get() = sealedToken == null

    val servers: List<ServerAddress>
        get() = listOfNotNull(lan.takeIf { it != server }, server)
}

class LinkStore(storage: Storage, private val box: SecretBox) {
    private val file = storage.file("link.json", Format(Link::toJson, JSONObject::toLink), hasBackup = true)
    private val current = MutableStateFlow(file.read().valueOrNull())

    val link: StateFlow<Link?> = current.asStateFlow()

    fun token(link: Link): String? = link.sealedToken?.let(box::open)

    @Synchronized
    fun create(server: ServerAddress, lan: ServerAddress?, deviceId: String, appName: String, token: String) {
        box.destroy()
        save(Link(server, lan, deviceId, appName, box.seal(token)))
    }

    @Synchronized
    fun whileCurrent(link: Link, change: (Link) -> Link, action: () -> Unit): Boolean {
        if (current.value != link) return false
        val changed = change(link)
        if (changed != link) save(changed)
        action()
        return true
    }

    @Synchronized
    fun revoke(link: Link) {
        whileCurrent(link, { it.copy(sealedToken = null) }, box::destroy)
    }

    @Synchronized
    fun clear() {
        current.value = null
        file.delete()
        box.destroy()
    }

    private fun save(link: Link) {
        current.value = link
        file.save(link)
    }
}

fun lanAddress(url: String?): ServerAddress? =
    (url?.let(ServerAddress::parse) as? AddressResult.Valid)?.address?.takeIf { it.isEncrypted }

private fun Link.toJson() = JSONObject()
    .put("server", server.origin)
    .put("lan", lan?.origin)
    .put("deviceId", deviceId)
    .put("appName", appName)
    .put("token", sealedToken)

private fun JSONObject.toLink() = Link(
    server = (ServerAddress.parse(getString("server")) as AddressResult.Valid).address,
    lan = lanAddress(getOrNull("lan", JSONObject::getString)),
    deviceId = getString("deviceId"),
    appName = getString("appName"),
    sealedToken = getOrNull("token", JSONObject::getString),
)
