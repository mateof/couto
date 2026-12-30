package io.github.mateof.couto.trebello

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

private const val LONGEST_LINE = 1024

enum class ServerEvent(val key: String) { READY("ready"), SYNC("sync"), REVOKED("revoked") }

class EventCall {
    private var connection: HttpURLConnection? = null
    private var isClosed = false

    @Synchronized
    fun opening(connection: HttpURLConnection) {
        this.connection = connection
        checkOpen()
    }

    @Synchronized
    fun checkOpen() {
        if (isClosed) throw IOException("The connection is no longer wanted")
    }

    @Synchronized
    fun close() {
        isClosed = true
        connection?.disconnect()
    }
}

class EventStream(
    private val links: LinkStore,
    private val api: DeviceApi,
    private val phone: PhoneSide,
    private val elapsedMillis: () -> Long,
    private val random: () -> Double,
) {
    private val network = MutableStateFlow(0)
    private val retry = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    var isOpen = false
        private set

    @Volatile
    private var heardAtMillis = 0L
    private var allowedFromMillis = 0L
    private var followedToken: String? = null

    suspend fun run(onFollowing: (Boolean) -> Unit, onSync: () -> Unit) {
        val targets = combine(links.link, network, ::Pair).distinctUntilChanged { (old, oldNetwork), (new, newNetwork) ->
            oldNetwork == newNetwork && old?.servers == new?.servers && old?.sealedToken == new?.sealedToken
        }
        targets.collectLatest { (link) ->
            if (link?.sealedToken != followedToken) allowedFromMillis = 0
            followedToken = link?.sealedToken
            val token = link?.let(links::token)
            if (link != null && token != null) follow(link, token, onFollowing, onSync)
        }
    }

    fun networkChanged() = network.update { it + 1 }

    fun checkConnection() {
        if (isOpen && elapsedMillis() - heardAtMillis > LONGEST_SILENCE_MILLIS) networkChanged() else retry.trySend(Unit)
    }

    private suspend fun follow(link: Link, token: String, onFollowing: (Boolean) -> Unit, onSync: () -> Unit) {
        var failures = 0
        var retryAtMillis = 0L
        while (true) {
            waitUntil(maxOf(retryAtMillis, allowedFromMillis))
            val startedAt = elapsedMillis()
            val reply = listen(link, token, onFollowing, onSync)
            if (reply == Reply.Revoked) {
                links.revoke(link)
                return onFollowing(false)
            }
            failures = if (elapsedMillis() - startedAt >= STABLE_MILLIS) 0 else failures
            val longest = (FIRST_RETRY_MILLIS shl failures.coerceAtMost(MOST_DOUBLINGS)).coerceAtMost(LONGEST_RETRY_MILLIS)
            failures++
            retryAtMillis = elapsedMillis() + longest / 2 + (longest / 2 * random()).toLong()
            val askedWait = (reply as? Reply.Refused)?.retryAfter ?: (reply as? Reply.Unexpected)?.retryAfter
            allowedFromMillis = elapsedMillis() + (askedWait?.coerceAtMost(longestAskedWait)?.toMillis() ?: 0)
        }
    }

    private suspend fun listen(link: Link, token: String, onFollowing: (Boolean) -> Unit, onSync: () -> Unit): Reply = coroutineScope {
        val call = EventCall()
        val reading = async(Dispatchers.IO) {
            try {
                api.events(
                    servers = link.servers,
                    token = token,
                    call = call,
                    onHeard = { heardAtMillis = elapsedMillis() },
                    onEvent = { event ->
                        if (event == ServerEvent.READY) {
                            isOpen = true
                            onFollowing(true)
                        }
                        onSync()
                    },
                    onClosed = {
                        if (isOpen) {
                            isOpen = false
                            onFollowing(false)
                        }
                    },
                )
            } catch (error: RuntimeException) {
                phone.reportFailure(error)
                Reply.NoConnection
            }
        }
        try {
            reading.await()
        } finally {
            call.close()
        }
    }

    private suspend fun waitUntil(millis: Long) {
        while (true) {
            val wait = millis - elapsedMillis()
            if (wait <= 0) return
            withTimeoutOrNull(wait) { retry.receive() }
        }
    }

    private companion object {
        const val LONGEST_SILENCE_MILLIS = 75_000L
        const val STABLE_MILLIS = 60_000L
        const val FIRST_RETRY_MILLIS = 2_000L
        const val LONGEST_RETRY_MILLIS = 5 * 60_000L
        const val MOST_DOUBLINGS = 8
        val longestAskedWait: Duration = Duration.ofHours(1)
    }
}

fun InputStream.readEvents(onHeard: () -> Unit, onEvent: (ServerEvent) -> Unit) {
    var event: ServerEvent? = null
    while (true) {
        val line = readShortLine() ?: return
        onHeard()
        when {
            line.startsWith("event:") -> event = line.substringAfter(":").trim().let { name -> ServerEvent.entries.find { it.key == name } }
            line.isEmpty() -> {
                event?.let(onEvent)
                if (event == ServerEvent.REVOKED) return
                event = null
            }
        }
    }
}

private fun InputStream.readShortLine(): String? {
    val line = StringBuilder()
    while (true) {
        val next = read()
        if (next == -1) return null
        if (next == '\n'.code) return line.toString().trimEnd('\r')
        if (line.length == LONGEST_LINE) throw IOException("The line is too long")
        line.append(next.toChar())
    }
}
