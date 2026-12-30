package io.github.mateof.couto.trebello

import io.github.mateof.couto.apps.InstalledApp
import io.github.mateof.couto.engine.ClockAnchor
import io.github.mateof.couto.security.SecretBox
import java.security.GeneralSecurityException
import java.time.Instant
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

    override fun now(): Instant = Instant.ofEpochMilli(SERVER_TIME)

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
