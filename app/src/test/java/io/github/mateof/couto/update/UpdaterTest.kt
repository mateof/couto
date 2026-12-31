package io.github.mateof.couto.update

import android.content.pm.PackageInstaller
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.trebello.Answer
import io.github.mateof.couto.trebello.FakeServer
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestUpdatePhone(private val server: FakeServer) : UpdatePhone {
    override var canInstall = true
    override var installed = ApkIdentity("couto", 1000, setOf("key"))
    var now: Instant = Instant.parse("2027-01-10T10:00:00Z")
    var isUnmetered = true
    var isConnected = true
    var isInCall = false
    var isLost = false
    var isInteractive = false
    var rejection: Throwable? = null
    var clockFailure: Throwable? = null
    var onIdentify: () -> Unit = {}
    var onInstall: () -> Unit = {}
    var connection: ((URL) -> HttpURLConnection)? = null
    val requested = mutableListOf<URL>()
    val installs = mutableListOf<String>()
    val sessions = mutableSetOf<Int>()
    val failures = mutableListOf<Throwable>()
    var awake = 0
    private var lastSession = 0

    override fun now(): Instant {
        clockFailure?.let { throw it }
        return now
    }

    override fun network(isUnmeteredOnly: Boolean): UpdateNetwork? = if (!isConnected || (isUnmeteredOnly && !isUnmetered)) {
        null
    } else {
        UpdateNetwork {
            synchronized(requested) { requested += it }
            connection?.takeIf { _ -> it.path.endsWith(".apk") }?.invoke(it) ?: URL(server.address.origin + it.path).openConnection() as HttpURLConnection
        }
    }

    override fun identityOf(apk: File): ApkIdentity? {
        onIdentify()
        val parts = apk.readText().split("|")
        return if (parts.size < 3) null else ApkIdentity(parts[0], parts[1].toLong(), setOf(parts[2]))
    }

    override fun reasonToWait(trigger: UpdateTrigger) = reasonToWait(trigger, isLost, isInCall, isInteractive)

    override fun prepareInstall(apk: File): Int {
        rejection?.let { throw it }
        installs += apk.readText()
        sessions += ++lastSession
        return lastSession
    }

    override fun install(sessionId: Int) {
        check(sessionId in sessions)
        onInstall()
    }

    override fun abandonInstalls(except: Int?) {
        sessions.removeAll { it != except }
    }

    override fun keepAwake(): Closeable {
        awake++
        return Closeable { awake-- }
    }

    override fun reportFailure(error: Throwable) {
        failures += error
    }
}

private class StreamConnection(url: URL, private val content: InputStream) : HttpURLConnection(url) {
    override fun getInputStream() = content

    override fun getResponseCode() = HTTP_OK

    override fun getHeaderField(name: String): String? = null

    override fun connect() = Unit

    override fun disconnect() = Unit

    override fun usingProxy() = false
}

private class Endless(private val onRead: () -> Unit = {}) : InputStream() {
    override fun read() = 0

    override fun read(target: ByteArray, start: Int, count: Int): Int {
        onRead()
        return count
    }
}

class UpdaterTest {
    private val test = TestStorage()
    private val server = FakeServer()
    private val phone = TestUpdatePhone(server)
    private val directory = File(test.backup, "update")
    private var elapsed = { 0L }
    private var updater = open()

    private fun open() = Updater(test.open(), directory, ReleaseServer { elapsed() }, phone, test.disk)

    @After
    fun close() = server.close()

    private fun apk(versionCode: Int = 2000, app: String = "couto", signer: String = "key") = "$app|$versionCode|$signer"

    private fun announcement(content: String = apk(), versionCode: Int = 2000, version: String = "0.2.0") = Answer(
        200,
        """{"version":"$version","versionCode":$versionCode,"sha256":"${sha256(content.encodeToByteArray())}",""" +
            """"url":"https://github.com/mateof/couto/releases/download/v$version/couto.apk"}""",
    )

    private fun publish(content: String = apk()) = server.answer(announcement(content), Answer(200, content))

    private fun automatic() = runBlocking { updater.updateWhenPossible() }

    private fun byParent() = runBlocking { updater.updateNow() }

    private fun finish(status: Int) = runBlocking { updater.installFinished(phone.sessions.single(), status) }

    private fun files() = directory.listFiles().orEmpty().map { it.name }

    private val record: UpdateRecord
        get() = updater.status.value.record

    @Test
    fun `an automatic update is downloaded and installed with the screen off`() {
        publish()

        automatic()

        assertEquals(listOf(apk()), phone.installs)
        assertEquals(1, record.installing?.sessionId)
        assertEquals(0, phone.awake)
    }

    @Test
    fun `it asks only for the files of the releases and says nothing about the phone`() {
        publish()

        automatic()

        assertEquals(
            listOf(LATEST_RELEASE_URL, "https://github.com/mateof/couto/releases/download/v0.2.0/couto.apk"),
            phone.requested.map(URL::toString),
        )
        server.received.forEach {
            assertEquals("Couto", it.headers["user-agent"])
            assertEquals("", it.body)
            assertEquals(emptySet<String>(), it.headers.keys - setOf("user-agent", "accept-encoding", "host", "accept", "connection", "cache-control", "pragma"))
        }
    }

    @Test
    fun `without any release there is nothing to fail`() {
        server.answer(Answer(404, "Not Found"))

        assertEquals(UpdateOutcome.UpToDate, byParent())

        assertEquals(LastCheck(phone.now, CheckResult.NO_RELEASES), record.lastCheck)
    }

    @Test
    fun `an older or equal version is not offered`() = listOf(900, 1000).forEach { versionCode ->
        server.answer(announcement(versionCode = versionCode))

        assertEquals(UpdateOutcome.UpToDate, byParent())

        assertNull(record.release)
        assertEquals(CheckResult.UP_TO_DATE, record.lastCheck?.result)
    }

    @Test
    fun `a version withdrawn before it is installed is forgotten`() {
        phone.isInteractive = true
        publish()
        automatic()
        assertEquals(listOf("couto-2000.apk"), files())

        server.answer(Answer(404))
        runBlocking { updater.check() }
        phone.isInteractive = false
        automatic()

        assertNull(record.release)
        assertEquals(emptyList<String>(), phone.installs)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `it follows redirects to https and no others`() {
        val content = apk()
        val moved = Answer(302, headers = mapOf("Location" to "https://files.example.org/signed?token=1"))
        server.answer(moved, announcement(content), moved, Answer(200, content))
        assertEquals(UpdateOutcome.Installing, byParent())
        assertEquals("https://files.example.org/signed?token=1", phone.requested[1].toString())

        listOf("http://files.example.org/couto.apk", "file:///data/couto.apk", "https://user@example.org/", "nothing://x").forEach {
            updater = Updater(TestStorage().open(), directory, ReleaseServer { 0 }, phone, test.disk)
            server.answer(Answer(302, headers = mapOf("Location" to it)))
            assertEquals(it, UpdateOutcome.CheckFailed(CheckResult.UNEXPECTED_ANSWER), byParent())
        }
    }

    @Test
    fun `endless redirects are given up`() {
        repeat(20) { server.answer(Answer(302, headers = mapOf("Location" to "/again"))) }

        assertEquals(UpdateOutcome.CheckFailed(CheckResult.UNEXPECTED_ANSWER), byParent())

        assertEquals(6, phone.requested.size)
    }

    @Test
    fun `an announcement too large is not read`() {
        server.answer(Answer(200, " ".repeat(17 * 1024) + announcement().body))

        assertEquals(UpdateOutcome.CheckFailed(CheckResult.UNEXPECTED_ANSWER), byParent())
    }

    @Test
    fun `a file that is not the expected one is deleted and never installed`() {
        val cases = mapOf(
            (apk() to "changed on the way") to UpdateProblem.DAMAGED,
            ("rubbish" to "rubbish") to UpdateProblem.DAMAGED,
            (apk(app = "other") to apk(app = "other")) to UpdateProblem.OTHER_APP,
            (apk(signer = "other") to apk(signer = "other")) to UpdateProblem.OTHER_SIGNER,
            (apk(versionCode = 900) to apk(versionCode = 900)) to UpdateProblem.WRONG_VERSION,
            (apk(versionCode = 3000) to apk(versionCode = 3000)) to UpdateProblem.WRONG_VERSION,
        )
        cases.forEach { (contents, problem) ->
            updater = Updater(TestStorage().open(), directory, ReleaseServer { 0 }, phone, test.disk)
            server.answer(announcement(contents.first), Answer(200, contents.second))

            assertEquals(UpdateOutcome.Failed(problem), byParent())

            assertEquals(emptyList<String>(), files())
        }
        assertEquals(emptyList<String>(), phone.installs)
    }

    @Test
    fun `a file larger than allowed is refused before reading it`() {
        server.answer(announcement(), Answer(200, "x", announcedBytes = (LARGEST_APK_BYTES + 1).toInt()))

        assertEquals(UpdateOutcome.Failed(UpdateProblem.TOO_LARGE), byParent())
    }

    @Test
    fun `without room for the file and its installation nothing is downloaded`() {
        test.disk.room = { 32L * 1024 * 1024 }
        publish()

        assertEquals(UpdateOutcome.Failed(UpdateProblem.NO_SPACE), byParent())

        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a download cut halfway is tried again after 15 minutes`() {
        server.answer(announcement(), Answer(200, "half", announcedBytes = 5000))
        automatic()
        assertEquals(UpdateProblem.NO_CONNECTION, record.failed?.problem)

        phone.now += Duration.ofMinutes(14)
        automatic()
        assertEquals(2, server.received.size)

        phone.now += Duration.ofMinutes(1)
        server.answer(Answer(200, apk()))
        automatic()
        assertEquals(1, phone.installs.size)
    }

    private fun cutAfter(saved: String) {
        phone.now += Duration.ofDays(1)
        phone.isInteractive = true
        publish()
        automatic()
        File(directory, "couto-2000.apk").delete()
        File(directory, "${sha256(apk().encodeToByteArray())}.part").writeText(saved)
        updater = open()
        server.received.clear()
    }

    private fun rest(start: Int, content: String) =
        Answer(206, content, mapOf("Content-Range" to "bytes $start-${start + content.length - 1}/${apk().length}"))

    @Test
    fun `a download cut by the end of the process asks only for the rest`() {
        cutAfter("couto|2")
        server.answer(announcement(), rest(7, "000|key"))

        assertEquals(UpdateOutcome.Installing, byParent())

        assertEquals("bytes=7-", server.received.last().headers["range"])
        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a file already whole when the process ended is installed without downloading it again`() {
        cutAfter(apk())
        server.answer(announcement())

        assertEquals(UpdateOutcome.Installing, byParent())

        assertEquals(1, server.received.size)
        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a download cut by the network keeps what it has and asks only for the rest`() {
        server.answer(announcement(), Answer(200, "couto|2", announcedBytes = apk().length))
        assertEquals(UpdateOutcome.Failed(UpdateProblem.NO_CONNECTION), byParent())

        server.answer(announcement(), rest(7, "000|key"))
        assertEquals(UpdateOutcome.Installing, byParent())

        assertEquals("bytes=7-", server.received.last().headers["range"])
        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a rescue cut by the network is tried every 15 minutes however many times it fails`() {
        repeat(4) {
            server.answer(announcement(), Answer(200, "couto|2", announcedBytes = apk().length))
            runBlocking { updater.rescue() }
            assertEquals(2 * (it + 1), server.received.size)
            assertEquals(UpdateProblem.NO_CONNECTION, record.failed?.problem)
            phone.now += Duration.ofMinutes(15)
        }
        publish()

        runBlocking { updater.rescue() }

        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a rescue that Android rejects still waits longer each time`() {
        publish()
        runBlocking { updater.rescue() }
        finish(PackageInstaller.STATUS_FAILURE_BLOCKED)
        phone.now += Duration.ofMinutes(15)
        server.answer(announcement())

        runBlocking { updater.rescue() }

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `if the server sends the whole file again it starts over`() {
        cutAfter("couto|2")
        publish()

        assertEquals(UpdateOutcome.Installing, byParent())

        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a rest that does not fit is not added and the next download starts clean`() {
        listOf(rest(3, "to|2000|key"), Answer(416)).forEach {
            cutAfter("couto|2")
            server.answer(announcement(), it)

            assertEquals(UpdateOutcome.Failed(UpdateProblem.UNEXPECTED_ANSWER), byParent())

            assertEquals(emptyList<String>(), files())
        }
    }

    @Test
    fun `a damaged beginning is never installed and is deleted`() {
        cutAfter("damaged")
        server.answer(announcement(), rest(7, "000|key"))

        assertEquals(UpdateOutcome.Failed(UpdateProblem.DAMAGED), byParent())

        assertEquals(emptyList<String>(), files())
        assertEquals(emptyList<String>(), phone.installs)
    }

    @Test
    fun `the beginning already saved counts for the largest size`() {
        cutAfter("couto|2")
        server.answer(announcement(), Answer(206, "x", mapOf("Content-Range" to "bytes 7-7/8"), announcedBytes = LARGEST_APK_BYTES.toInt() - 6))

        assertEquals(UpdateOutcome.Failed(UpdateProblem.TOO_LARGE), byParent())
    }

    @Test
    fun `a download that never ends is given up`() {
        val times = ArrayDeque(listOf(0L, 0L, 0L, Duration.ofMinutes(16).toMillis()))
        elapsed = { if (times.size > 1) times.removeFirst() else times.first() }
        publish()

        assertEquals(UpdateOutcome.Failed(UpdateProblem.NO_CONNECTION), byParent())
    }

    @Test
    fun `with metered data it checks but waits to download for a network without limit`() {
        phone.isUnmetered = false
        publish()

        automatic()
        assertEquals(WaitReason.UNMETERED_NETWORK, updater.status.value.waiting)
        assertEquals(1, server.received.size)

        phone.isUnmetered = true
        automatic()
        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `a parent downloads with metered data and installs with the screen on`() {
        phone.isUnmetered = false
        phone.isInteractive = true
        publish()

        assertEquals(UpdateOutcome.Installing, byParent())
    }

    @Test
    fun `what was downloaded with the screen on is installed later without downloading it again`() {
        phone.isInteractive = true
        publish()
        automatic()
        assertEquals(WaitReason.SCREEN_ON, updater.status.value.waiting)
        assertEquals(emptyList<String>(), phone.installs)

        updater = open()
        phone.isInteractive = false
        phone.isConnected = false
        automatic()

        assertEquals(listOf(apk()), phone.installs)
        assertEquals(2, server.received.size)
    }

    @Test
    fun `a call makes even a parent wait and the update goes on afterwards`() {
        phone.isInCall = true
        publish()
        assertEquals(UpdateOutcome.Waiting(WaitReason.CALL), byParent())

        phone.isInCall = false
        automatic()

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `a downloaded file changed afterwards is downloaded again`() {
        phone.isInteractive = true
        publish()
        automatic()
        File(directory, "couto-2000.apk").writeText("changed")

        phone.isInteractive = false
        server.answer(Answer(200, apk()))
        automatic()

        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `there are never two installations at once`() {
        publish()
        runBlocking { List(5) { async { updater.updateNow() } }.awaitAll() }
        automatic()

        assertEquals(1, phone.installs.size)
        assertEquals(setOf(1), phone.sessions)
    }

    @Test
    fun `an installation without an answer counts as failed after 10 minutes`() {
        publish()
        automatic()

        updater = open()
        phone.now += Duration.ofMinutes(9)
        automatic()
        assertEquals(1, record.installing?.sessionId)

        phone.now += Duration.ofMinutes(1)
        automatic()
        assertNull(record.installing)
        assertEquals(UpdateProblem.NO_ANSWER, record.failed?.problem)
        assertEquals(emptySet<Int>(), phone.sessions)
        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `a rejected version is kept waiting also after a restart and a newer one is not`() {
        publish()
        automatic()
        finish(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
        assertEquals(FailedUpdate(phone.now, UpdateProblem.INCOMPATIBLE, 1, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE), record.failed)
        assertEquals(emptyList<String>(), files())

        updater = open()
        phone.now += Duration.ofMinutes(59)
        automatic()
        assertEquals(1, phone.installs.size)

        phone.now += Duration.ofMinutes(1)
        server.answer(Answer(200, apk()))
        automatic()
        finish(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
        assertEquals(2, record.failed?.count)

        server.answer(announcement(apk(3000), 3000, "0.3.0"), Answer(200, apk(3000)))
        phone.now += Duration.ofHours(6)
        automatic()
        assertEquals(apk(3000), phone.installs.last())
    }

    @Test
    fun `a request for confirmation is a failure and its session is abandoned`() {
        publish()
        automatic()

        finish(PackageInstaller.STATUS_PENDING_USER_ACTION)

        assertEquals(UpdateProblem.NEEDS_CONFIRMATION, record.failed?.problem)
        assertEquals(emptySet<Int>(), phone.sessions)
    }

    @Test
    fun `the answer of an abandoned installation changes nothing`() {
        publish()
        automatic()

        runBlocking { updater.installFinished(99, PackageInstaller.STATUS_FAILURE_ABORTED) }

        assertEquals(1, record.installing?.sessionId)
    }

    @Test
    fun `the new version starts clean`() {
        publish()
        automatic()

        phone.installed = phone.installed.copy(versionCode = 2000)
        updater = open()
        finish(PackageInstaller.STATUS_SUCCESS)

        assertEquals(UpdateRecord(LastCheck(phone.now, CheckResult.UP_TO_DATE)), record)
        assertEquals(emptyList<String>(), files())
        assertEquals(emptySet<Int>(), phone.sessions)
    }

    @Test
    fun `leftovers of other downloads and sessions are removed`() {
        directory.mkdirs()
        listOf("couto-1500.apk", "couto-2000.apk.part").forEach { File(directory, it).writeText("old") }
        phone.sessions += 77
        server.answer(Answer(404))

        automatic()

        assertEquals(emptyList<String>(), files())
        assertEquals(emptySet<Int>(), phone.sessions)
    }

    @Test
    fun `an error of Android is a failure of the version and does not stop Couto`() =
        listOf(SecurityException("no"), IOException("no")).forEach {
            updater = Updater(TestStorage().open(), directory, ReleaseServer { 0 }, phone, test.disk)
            phone.rejection = it
            publish()

            assertEquals(UpdateOutcome.Failed(UpdateProblem.REJECTED), byParent())

            assertEquals(it, phone.failures.last())
            assertNull(record.installing)
        }

    @Test
    fun `without being device owner it does nothing by itself and explains it when asked`() {
        phone.canInstall = false
        automatic()
        assertEquals(0, server.received.size)

        server.answer(announcement())
        assertEquals(UpdateOutcome.Failed(UpdateProblem.NOT_DEVICE_OWNER), byParent())
        assertEquals(1, server.received.size)
        assertEquals(emptyList<String>(), phone.installs)
        assertFalse(File(test.main, "updates.json").exists())
    }

    @Test
    fun `without a connection it does not check by itself and says so when asked`() {
        phone.isConnected = false
        automatic()
        assertNull(record.lastCheck)

        assertEquals(UpdateOutcome.CheckFailed(CheckResult.NO_CONNECTION), byParent())
    }

    @Test
    fun `it does not check again before 6 hours`() {
        server.answer(Answer(404), Answer(404))
        automatic()
        phone.now += Duration.ofMinutes(359)
        automatic()
        assertEquals(1, server.received.size)

        phone.now += Duration.ofMinutes(1)
        automatic()
        assertEquals(2, server.received.size)
    }

    @Test
    fun `releasing the phone leaves nothing behind`() {
        phone.isInteractive = true
        publish()
        automatic()

        updater.forget()

        assertEquals(UpdateStatus(), updater.status.value)
        assertFalse(directory.exists())
        assertFalse(File(test.main, "updates.json").exists())
    }

    @Test
    fun `a damaged record does not stop the updates`() {
        test.damage("updates.json", test.main)
        updater = open()
        publish()

        automatic()

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `what is being installed is on disk before Android is asked to install it`() {
        var saved: UpdateRecord? = null
        phone.onInstall = { saved = test.open().updateFile().read().valueOrNull() }
        publish()

        automatic()

        assertEquals(1, saved?.installing?.sessionId)
    }

    @Test
    fun `a file of unknown length is given up when it passes the limit`() {
        var reads = 0
        phone.connection = { StreamConnection(it, Endless { if (++reads > LARGEST_APK_BYTES / 1024) throw IOException("read too much") }) }
        server.answer(announcement())

        assertEquals(UpdateOutcome.Failed(UpdateProblem.TOO_LARGE), byParent())

        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a phone released during the download installs nothing`() {
        phone.onIdentify = { phone.canInstall = false }
        publish()

        assertEquals(UpdateOutcome.Failed(UpdateProblem.NOT_DEVICE_OWNER), byParent())

        assertEquals(emptyList<String>(), phone.installs)
    }

    @Test
    fun `an error while a failure is recorded does not leave the updater`() {
        phone.clockFailure = IllegalStateException("no clock")

        assertEquals(UpdateOutcome.Failed(UpdateProblem.REJECTED), byParent())
        automatic()

        assertEquals(0, phone.awake)
        phone.clockFailure = null
        publish()
        assertEquals(UpdateOutcome.Installing, byParent())
    }

    @Test
    fun `errors that are not exceptions are failures too`() {
        phone.rejection = NoClassDefFoundError("missing")
        publish()

        assertEquals(UpdateOutcome.Failed(UpdateProblem.REJECTED), byParent())
    }

    @Test
    fun `releasing during a download stops it and leaves nothing behind`() = runBlocking {
        val hasStarted = CountDownLatch(1)
        phone.connection = { StreamConnection(it, Endless { hasStarted.countDown(); Thread.sleep(20) }) }
        server.answer(announcement())
        val download = launch(Dispatchers.Default) { updater.updateNow() }
        withContext(Dispatchers.IO) { hasStarted.await() }

        phone.canInstall = false
        updater.stop()
        withTimeout(1_000) { download.join() }
        updater.forget()

        assertEquals(UpdateStatus(), updater.status.value)
        assertFalse(directory.exists())
        assertFalse(File(test.main, "updates.json").exists())
    }

    @Test
    fun `a download that outlives the release leaves nothing behind either`() = runBlocking {
        val hasStarted = CountDownLatch(1)
        val isForgotten = CountDownLatch(1)
        phone.connection = { StreamConnection(it, Endless { hasStarted.countDown(); isForgotten.await() }) }
        server.answer(announcement())
        val download = launch(Dispatchers.Default) { updater.updateNow() }
        withContext(Dispatchers.IO) { hasStarted.await() }

        updater.forget()
        isForgotten.countDown()
        download.join()

        assertEquals(UpdateStatus(), updater.status.value)
        assertFalse(directory.exists())
        assertFalse(File(test.main, "updates.json").exists())
        assertEquals(emptyList<String>(), phone.installs)
    }

    @Test
    fun `the release waits for the answer of an installation already confirmed`() = runBlocking {
        publish()
        updater.updateWhenPossible()
        phone.canInstall = false

        val stop = launch(Dispatchers.Default) { updater.stop() }
        delay(300)
        assertFalse(stop.isCompleted)
        assertEquals(emptySet<Int>(), phone.sessions)
        updater.installFinished(1, PackageInstaller.STATUS_FAILURE_ABORTED)
        withTimeout(5_000) { stop.join() }

        updater.forget()
        assertEquals(UpdateStatus(), updater.status.value)
    }

    @Test
    fun `after a release that did not finish the updates go on`() = runBlocking {
        updater.stop()
        publish()

        assertEquals(UpdateOutcome.Installing, updater.updateNow())
    }

    @Test
    fun `after 3 days without a network without limit any network is used`() {
        phone.isUnmetered = false
        publish()
        automatic()
        assertEquals(phone.now, record.unmeteredWaitSince)

        val start = phone.now
        phone.now = start + Duration.ofHours(71)
        updater = open()
        server.answer(announcement())
        automatic()
        assertEquals(WaitReason.UNMETERED_NETWORK, updater.status.value.waiting)
        assertEquals(start, record.unmeteredWaitSince)

        phone.now = start + Duration.ofHours(72)
        server.answer(Answer(200, apk()))
        automatic()

        assertEquals(listOf(apk()), phone.installs)
        assertNull(record.unmeteredWaitSince)
    }

    @Test
    fun `a parent who updates during a call leaves it ready in spite of earlier failures`() {
        publish()
        automatic()
        finish(PackageInstaller.STATUS_FAILURE_BLOCKED)
        phone.isInCall = true
        publish()
        assertEquals(UpdateOutcome.Waiting(WaitReason.CALL), byParent())

        phone.isInCall = false
        automatic()

        assertEquals(2, phone.installs.size)
    }

    @Test
    fun `in lost mode nothing is downloaded and the update goes on when it ends`() {
        phone.isLost = true
        server.answer(announcement())

        automatic()
        assertEquals(WaitReason.LOST_MODE, updater.status.value.waiting)
        server.answer(announcement())
        assertEquals(UpdateOutcome.Waiting(WaitReason.LOST_MODE), byParent())
        assertTrue(phone.requested.none { it.path.endsWith(".apk") })

        phone.isLost = false
        server.answer(Answer(200, apk()))
        automatic()
        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `lost mode activated during the download stops the installation`() {
        publish()
        phone.onIdentify = { phone.isLost = true }

        assertEquals(UpdateOutcome.Waiting(WaitReason.LOST_MODE), byParent())

        assertEquals(emptyList<String>(), phone.installs)
    }

    @Test
    fun `a version that crashes is rescued also in lost mode`() {
        phone.isLost = true
        publish()

        runBlocking { updater.rescue() }

        assertEquals(listOf(apk()), phone.installs)
    }

    @Test
    fun `updating to the end waits for the answer of Android and gives its reason`() = runBlocking {
        publish()
        val outcome = async(Dispatchers.Default) { updater.updateToTheEnd() }
        withTimeout(5_000) { while (updater.status.value.record.installing == null) delay(5) }
        assertTrue(outcome.isActive)

        updater.installFinished(phone.sessions.single(), PackageInstaller.STATUS_FAILURE_BLOCKED)

        assertEquals(UpdateOutcome.Failed(UpdateProblem.BLOCKED), withTimeout(5_000) { outcome.await() })
    }

    @Test
    fun `an automatic retry that waits for the screen still remembers its failures`() {
        publish()
        automatic()
        finish(PackageInstaller.STATUS_FAILURE_BLOCKED)
        phone.now += Duration.ofHours(1)
        phone.isInteractive = true
        server.answer(Answer(200, apk()))
        automatic()

        assertEquals(WaitReason.SCREEN_ON, updater.status.value.waiting)
        assertEquals(1, record.failed?.count)
    }

    @Test
    fun `the record of updates never spends the space reserved for the rules`() {
        test.open().saveUnsaved()
        val reserve = File(test.main, "reserve")
        assertTrue(reserve.exists())
        updater = open()
        test.fillDisk()
        server.answer(Answer(404))

        automatic()

        assertEquals(CheckResult.NO_RELEASES, record.lastCheck?.result)
        assertTrue(reserve.exists())
    }
}
