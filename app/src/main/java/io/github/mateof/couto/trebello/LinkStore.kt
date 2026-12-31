package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.security.SecretBox
import io.github.mateof.couto.security.UnlockKey
import java.security.GeneralSecurityException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class Link(
    val server: ServerAddress,
    val lan: ServerAddress?,
    val deviceId: String,
    val appName: String,
    val keyAlias: String,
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
    private val file = storage.file("link.json", Format(Link::toJson, JSONObject::toLink, listOf(::withoutUnlockKey, ::withSharedKeyAlias)), hasBackup = true)
    private val current = MutableStateFlow(file.read().valueOrNull())

    val link: StateFlow<Link?> = current.asStateFlow()

    @Volatile
    var onRevoked: () -> Unit = {}

    @Volatile
    var generation = 0
        private set

    fun token(link: Link): String? = link.sealedToken?.let { box.open(link.keyAlias, it) }

    fun unlockKey(): UnlockKey? {
        val link = current.value?.takeUnless { it.isRevoked } ?: return null
        return link.sealedUnlockKey?.let { box.open(link.keyAlias, it) }?.let(UnlockKey::fromHex)
    }

    @Synchronized
    fun createUnlockKeyIfMissing(link: Link) {
        if (current.value.isSamePairingAs(link) && unlockKey() == null) save(checkNotNull(current.value).withNewUnlockKey())
    }

    @Synchronized
    fun unlockKeySent(link: Link) {
        whileCurrent(link, { it.copy(isUnlockKeySent = true) }) {}
    }

    @Synchronized
    fun create(
        startedIn: Int,
        server: ServerAddress,
        lan: ServerAddress?,
        deviceId: String,
        appName: String,
        token: String,
        onCreated: () -> Unit,
    ): Boolean {
        if (generation != startedIn) return false
        val alias = "trebello-${UUID.randomUUID()}"
        val link = try {
            Link(server, lan, deviceId, appName, alias, box.seal(alias, token)).withNewUnlockKey()
        } catch (error: GeneralSecurityException) {
            box.keepOnly(current.value?.keyAlias)
            throw error
        }
        if (save(link)) box.keepOnly(alias)
        onCreated()
        return true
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
        whileCurrent(link, { it.copy(sealedToken = null, sealedUnlockKey = null, isUnlockKeySent = false) }) {
            box.keepOnly(null)
            onRevoked()
        }
    }

    @Synchronized
    fun clear() {
        generation++
        current.value = null
        file.delete()
        box.keepOnly(null)
    }

    @Synchronized
    fun whileNotRevoked(action: () -> Unit): Boolean = current.value?.isRevoked == false && whileLinked(action)

    @Synchronized
    fun whileLinked(action: () -> Unit): Boolean {
        if (current.value == null) return false
        action()
        return true
    }

    private fun Link?.isSamePairingAs(other: Link) = this?.sealedToken == other.sealedToken

    private fun Link.withNewUnlockKey() = copy(sealedUnlockKey = box.seal(keyAlias, UnlockKey.generate().toHex()), isUnlockKeySent = false)

    private fun save(link: Link): Boolean {
        current.value = link
        return file.save(link)
    }
}

fun lanAddress(url: String?): ServerAddress? =
    (url?.let(ServerAddress::parse) as? AddressResult.Valid)?.address?.takeIf { it.isEncrypted }

private fun Link.toJson() = JSONObject()
    .put("server", server.origin)
    .put("lan", lan?.origin)
    .put("deviceId", deviceId)
    .put("appName", appName)
    .put("keyAlias", keyAlias)
    .put("token", sealedToken)
    .put("unlockKey", sealedUnlockKey)
    .put("isUnlockKeySent", isUnlockKeySent)

private fun JSONObject.toLink() = Link(
    server = (ServerAddress.parse(getString("server")) as AddressResult.Valid).address,
    lan = lanAddress(getOrNull("lan", JSONObject::getString)),
    deviceId = getString("deviceId"),
    appName = getString("appName"),
    keyAlias = getString("keyAlias"),
    sealedToken = getOrNull("token", JSONObject::getString),
    sealedUnlockKey = getOrNull("unlockKey", JSONObject::getString),
    isUnlockKeySent = getBoolean("isUnlockKeySent"),
)

private fun withoutUnlockKey(link: JSONObject): JSONObject = link.put("isUnlockKeySent", false)

private fun withSharedKeyAlias(link: JSONObject): JSONObject = link.put("keyAlias", "trebello")
