package io.github.mateof.couto.update

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.trebello.Answer
import io.github.mateof.couto.trebello.FakeServer
import java.io.File
import java.time.Duration
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RescueTest {
    private val test = TestStorage()
    private val server = FakeServer()
    private val phone = TestUpdatePhone(server).apply { isInteractive = true }
    private val content = "couto|2000|key"
    private val announcement = Answer(
        200,
        """{"version":"0.2.0","versionCode":2000,"sha256":"${sha256(content.encodeToByteArray())}",""" +
            """"url":"https://github.com/mateof/couto/releases/download/v0.2.0/couto.apk"}""",
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun close() = server.close()

    private fun updater() = Updater(test.open(), File(test.backup, "update"), ReleaseServer { 0 }, phone, test.disk)

    private fun rescue(updater: Updater = updater()): Long = measureTimeMillis { runBlocking { waitForRescue(scope, longestMillis = 1_000) { updater.it() } } }

    @Test
    fun `it does not wait the 6 hours nor for the screen to turn off`() {
        server.answer(Answer(404))
        rescue()
        phone.now += Duration.ofMinutes(15)
        server.answer(announcement, Answer(200, content))

        rescue()

        assertEquals(listOf(content), phone.installs)
    }

    @Test
    fun `any network is good to be rescued`() {
        phone.isUnmetered = false
        server.answer(announcement, Answer(200, content))

        rescue()

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `a call is respected and the download is kept for the next time`() {
        phone.isInCall = true
        server.answer(announcement, Answer(200, content))
        rescue()
        assertEquals(emptyList<String>(), phone.installs)

        phone.isInCall = false
        phone.isConnected = false
        phone.now += Duration.ofMinutes(15)
        rescue()

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `GitHub is asked once every 15 minutes even if every start is a rescue`() {
        server.answer(Answer(404), Answer(404))
        repeat(5) { rescue() }
        assertEquals(1, server.received.size)

        phone.now += Duration.ofMinutes(15)
        repeat(5) { rescue() }
        assertEquals(2, server.received.size)
    }

    @Test
    fun `a start without a network does not use up the rescue`() {
        phone.isConnected = false
        rescue()
        phone.isConnected = true
        server.answer(announcement, Answer(200, content))

        rescue()

        assertEquals(1, phone.installs.size)
    }

    @Test
    fun `if it cannot be remembered that it was tried it is not tried`() {
        test.disk.isFull = true

        rescue()

        assertEquals(0, server.received.size)
    }

    @Test
    fun `Couto starts soon when GitHub does not answer`() {
        server.answer(Answer(404, delayMillis = 5_000))

        assertTrue(rescue() in 900..3_000)
    }

    @Test
    fun `Couto starts even if the download does not end`() {
        server.answer(announcement, Answer(200, content, delayMillis = 10_000))

        assertTrue(rescue() in 900..3_000)
    }

    @Test
    fun `Android never waits for the start longer than it allows`() {
        assertTrue(LONGEST_RESCUE_WAIT_MILLIS < 5_000)
    }

    @Test
    fun `a download cut by the end of the process goes on where it was`() {
        val directory = File(test.backup, "update")
        phone.isInCall = true
        server.answer(announcement, Answer(200, content))
        rescue()
        phone.isInCall = false
        File(directory, "couto-2000.apk").delete()
        File(directory, "${sha256(content.encodeToByteArray())}.part").writeText("couto|2")
        phone.now += Duration.ofMinutes(15)
        server.answer(announcement, Answer(206, "000|key", mapOf("Content-Range" to "bytes 7-13/14")))

        rescue()

        assertEquals("bytes=7-", server.received.last().headers["range"])
        assertEquals(listOf(content), phone.installs)
    }

    @Test
    fun `a failure of the rescue lets Couto start`() {
        runBlocking { waitForRescue(scope, longestMillis = 1_000) { delay(1) } }

        phone.clockFailure = NoClassDefFoundError("missing")
        assertTrue(rescue() < 1_000)
    }

    @Test
    fun `a rejected version is not installed again on every start`() {
        phone.rejection = SecurityException("no")
        server.answer(announcement, Answer(200, content))
        rescue()
        phone.now += Duration.ofMinutes(15)
        server.answer(announcement, Answer(200, content))
        rescue()

        assertEquals(1, phone.failures.size)
    }
}
