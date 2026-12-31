package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.location.Located
import io.github.mateof.couto.location.TrackLog
import io.github.mateof.couto.security.SecretBox
import io.github.mateof.couto.data.StateStore
import io.github.mateof.couto.data.Storage
import java.io.Closeable
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

class TestBox : SecretBox {
    var key = 7
    var isBroken = false
    val aliases = mutableSetOf<String>()
    val isDestroyed: Boolean
        get() = aliases.isEmpty()

    override fun seal(alias: String, secret: String): String {
        aliases += alias
        if (isBroken) throw GeneralSecurityException("No key")
        return "$alias/$key:" + secret.map { (it.code + key).toChar() }.joinToString("")
    }

    override fun open(alias: String, sealed: String): String? =
        sealed.takeIf { alias in aliases && it.startsWith("$alias/$key:") }?.substringAfter(":")?.map { (it.code - key).toChar() }?.joinToString("")

    override fun keepOnly(alias: String?) {
        aliases.retainAll { it == alias }
    }
}

class TestPhone : PhoneSide {
    @Volatile
    override var isInteractive = true
    var anchor: ClockAnchor? = null
    var changes = 0
    val waits = CopyOnWriteArrayList<Long?>()

    var time: Instant = Instant.ofEpochMilli(SERVER_TIME)
    var problem: String? = null
    var isReleasing = false

    var onVersionRead: () -> Unit = {}

    @Volatile
    override var installedVersion = 1000L
        get() {
            onVersionRead()
            return field
        }
    var whileUpdating: suspend () -> Unit = {}
    var whileActing: suspend () -> Unit = {}
    var onForgotten: () -> Unit = {}
    val actions = CopyOnWriteArrayList<String>()

    override fun now(): Instant = time

    var onAwake: () -> Unit = {}

    override fun keepAwake(): Closeable {
        onAwake()
        return Closeable {}
    }

    override suspend fun ring() = act("ring")

    override suspend fun refreshReport() = act("report")

    var located: Located = Located.NotFound("sin_posicion")

    override suspend fun locate(lastRecorded: () -> Position?): Located {
        act("locate")
        return located
    }

    override suspend fun update(): String? {
        actions += "update"
        whileUpdating()
        return problem
    }

    override suspend fun release(onFinished: suspend (problem: String?) -> Unit): Boolean {
        if (isReleasing) return false
        onFinished(act("release"))
        if (problem == null) onForgotten()
        return true
    }

    private suspend fun act(action: String): String? {
        actions += action
        whileActing()
        return problem
    }

    override fun describe() = PhoneDescription("Brand Model", "Model", "1.2.3")

    override fun learnTime(anchor: ClockAnchor) {
        this.anchor = anchor
    }

    override fun wakeIn(waitMillis: Long?) {
        waits += waitMillis
    }

    override fun rulesChanged() {
        changes++
    }

    @Volatile
    var report: PhoneReport? = null
    var apps = emptyList<InstalledApp>()

    override fun report() = report

    override fun installedApps() = apps

    override fun appName(app: String) = "The $app"

    override fun reportFailure(error: Exception) = Unit
}

fun trebelloIn(storage: Storage, store: StateStore, links: LinkStore, outbox: Outbox, phone: PhoneSide, elapsed: () -> Long): Trebello {
    val api = DeviceApi(elapsed)
    val reports = Reports(outbox, phone, elapsed)
    val track = TrackLog(storage) { ZoneId.of("Europe/Madrid") }
    return Trebello(
        links = links,
        store = store,
        api = api,
        plan = SyncPlan(elapsed) { 1.0 },
        phone = phone,
        outbox = outbox,
        reports = reports,
        events = EventStream(links, api, phone, elapsed) { 0.0 },
        orders = OrderRunner(storage, links, outbox, reports, phone, track, elapsed),
        track = track,
    )
}
