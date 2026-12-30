package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.security.SecretBox
import io.github.mateof.couto.security.UnlockKey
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
    val sealedUnlockKey: String? = null,
    val isUnlockKeySent: Boolean = false,
) {
    val isRevoked: Boolean
        get() = sealedToken == null

    val hasUnlockCodes: Boolean
        get() = !isRevoked && sealedUnlockKey != null && isUnlockKeySent

    fun isSamePhoneAs(other: Link): Boolean = server == other.server && deviceId == other.deviceId

    val servers: List<ServerAddress>
        get() = listOfNotNull(lan.takeIf { it != server }, server)
}

class LinkStore(storage: Storage, private val box: SecretBox) {
    private val file = storage.file("link.json", Format(Link::toJson, JSONObject::toLink, listOf(::withoutUnlockKey)), hasBackup = true)
    private val current = MutableStateFlow(file.read().valueOrNull())

    val link: StateFlow<Link?> = current.asStateFlow()

    fun token(link: Link): String? = link.sealedToken?.let(box::open)

    fun unlockKey(): UnlockKey? = current.value?.takeUnless { it.isRevoked }?.sealedUnlockKey?.let(box::open)?.let(UnlockKey::fromHex)

    @Synchronized
    fun createUnlockKeyIfMissing(link: Link) {
        if (current.value.isSamePairingAs(link) && unlockKey() == null) save(checkNotNull(current.value).withNewUnlockKey())
    }

    @Synchronized
    fun unlockKeySent(link: Link) {
        whileCurrent(link, { it.copy(isUnlockKeySent = true) }) {}
    }

    @Synchronized
    fun create(server: ServerAddress, lan: ServerAddress?, deviceId: String, appName: String, token: String) {
        box.destroy()
        save(Link(server, lan, deviceId, appName, box.seal(token)).withNewUnlockKey())
    }

    @Synchronized
    fun whileCurrent(link: Link, change: (Link) -> Link, action: () -> Unit): Boolean {
        val latest = current.value ?: return false
        if (!latest.isSamePairingAs(link)) return false
        val changed = change(latest)
        if (changed != latest) save(changed)
        action()
        return true
    }

    @Synchronized
    fun revoke(link: Link) {
        whileCurrent(link, { it.copy(sealedToken = null, sealedUnlockKey = null, isUnlockKeySent = false) }, box::destroy)
    }

    @Synchronized
    fun clear() {
        current.value = null
        file.delete()
        box.destroy()
    }

    @Synchronized
    fun whileLinked(action: () -> Unit): Boolean {
        if (current.value == null) return false
        action()
        return true
    }

    private fun Link?.isSamePairingAs(other: Link) = this?.sealedToken == other.sealedToken

    private fun Link.withNewUnlockKey() = copy(sealedUnlockKey = box.seal(UnlockKey.generate().toHex()), isUnlockKeySent = false)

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
    .put("unlockKey", sealedUnlockKey)
    .put("isUnlockKeySent", isUnlockKeySent)

private fun JSONObject.toLink() = Link(
    server = (ServerAddress.parse(getString("server")) as AddressResult.Valid).address,
    lan = lanAddress(getOrNull("lan", JSONObject::getString)),
    deviceId = getString("deviceId"),
    appName = getString("appName"),
    sealedToken = getOrNull("token", JSONObject::getString),
    sealedUnlockKey = getOrNull("unlockKey", JSONObject::getString),
    isUnlockKeySent = getBoolean("isUnlockKeySent"),
)

private fun withoutUnlockKey(link: JSONObject): JSONObject = link.put("isUnlockKeySent", false)
