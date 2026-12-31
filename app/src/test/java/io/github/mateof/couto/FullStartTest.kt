package io.github.mateof.couto

import io.github.mateof.couto.data.ReleaseReport
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.update.waitForRescue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullStartTest {
    private val main = Executors.newSingleThreadExecutor { Thread(it, "main-thread") }
    private val steps = CopyOnWriteArrayList<String>()
    private val hasStarted = CountDownLatch(1)
    private val rescueCanEnd = CountDownLatch(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })
    private var isUnlocked = true
    private var isFailing = false
    private var canManage = true
    private var wasReleaseCutOff = false
    private var startServices = {}
    private var rescue: suspend () -> Unit = { rescueCanEnd.await() }

    private val start = FullStart(
        scope = scope,
        isUnlocked = { isUnlocked },
        installGuard = { steps += "guard" },
        isFailing = { isFailing },
        rescue = {
            steps += "rescue"
            rescue()
        },
        endLockedBoot = { steps += "end of the locked boot in ${if (isInMain()) "main" else "background"}" },
        wasReleaseCutOff = { wasReleaseCutOff && report.wasInterrupted },
        startServices = {
            steps += "services in ${if (isInMain()) "main" else threadName().substringBefore("-")}"
            startServices()
        },
        canManage = { canManage },
        launchMonitor = {
            steps += "monitor"
            hasStarted.countDown()
        },
    )
    private val afterUnlock = listOf("end of the locked boot in background", "services in DefaultDispatcher", "monitor")

    private fun threadName() = Thread.currentThread().name.substringBefore(" @")

    private fun isInMain() = threadName() == "main-thread"

    @After
    fun close() {
        rescueCanEnd.countDown()
        main.shutdownNow()
    }

    private fun onMain(action: () -> Unit) = main.submit(action).get(2, TimeUnit.SECONDS)

    private fun waitForServices() = assertTrue(hasStarted.await(3, TimeUnit.SECONDS))

    @Test
    fun `without recent failures everything starts at once after the unlock`() {
        onMain(start::startAfterUnlock)
        waitForServices()

        assertEquals(listOf("guard") + afterUnlock, steps)
    }

    @Test
    fun `after the unlock neither the rescue nor the rest hold the main thread`() {
        isFailing = true

        onMain(start::startAfterUnlock)
        onMain { steps += "main is free" }
        assertEquals(1L, hasStarted.count)
        rescueCanEnd.countDown()
        waitForServices()

        assertEquals("guard", steps.first())
        assertEquals(afterUnlock, steps.takeLast(3))
        assertEquals(setOf("guard", "rescue", "main is free") + afterUnlock, steps.toSet())
    }

    @Test
    fun `a rescue that never ends only delays the rest`() {
        isFailing = true
        rescue = { waitForRescue(scope, longestMillis = 300) { awaitCancellation() } }

        onMain(start::startAfterUnlock)

        waitForServices()
    }

    @Test
    fun `a start with the phone already unlocked waits for the rescue before anything else`() {
        isFailing = true
        val process = thread(name = "process") { start.startWithProcess() }

        Thread.sleep(300)
        assertFalse(start.isReady.value)
        assertFalse("services in process" in steps)
        assertTrue(process.isAlive)
        rescueCanEnd.countDown()
        process.join(3_000)

        assertEquals(listOf("guard", "rescue", "services in process"), steps)
        onMain(start::startMonitor)
        assertEquals("monitor", steps.last())
    }

    @Test
    fun `the notice of the unlock and other components start everything only once`() {
        isFailing = true
        val ready = CountDownLatch(1)
        val components = List(16) {
            thread {
                ready.await()
                start.startAfterUnlock()
            }
        }

        ready.countDown()
        components.forEach { it.join(3_000) }
        onMain(start::startAfterUnlock)
        rescueCanEnd.countDown()
        waitForServices()
        onMain(start::startAfterUnlock)
        onMain(start::startWithProcess)

        assertEquals(listOf("guard", "rescue") + afterUnlock, steps)
    }

    @Test
    fun `if the rescue fails halfway the rest starts anyway and only once`() {
        isFailing = true
        rescue = { error("The rescue broke") }

        onMain(start::startAfterUnlock)
        waitForServices()
        onMain(start::startAfterUnlock)

        assertEquals(listOf("guard", "rescue") + afterUnlock, steps)
    }

    @Test
    fun `a component created before the unlock starts nothing and does not use up the start`() {
        isUnlocked = false
        onMain(start::startAfterUnlock)
        assertEquals(emptyList<String>(), steps)

        isUnlocked = true
        onMain(start::startAfterUnlock)

        waitForServices()
        assertEquals(listOf("guard") + afterUnlock, steps)
    }

    @Test
    fun `a component that asks for the monitor during the rescue starts nothing and the monitor starts at the end`() {
        isFailing = true
        onMain(start::startAfterUnlock)
        repeat(3) { onMain(start::startMonitor) }

        assertFalse(start.isReady.value)
        assertFalse("monitor" in steps)
        rescueCanEnd.countDown()
        waitForServices()

        assertTrue(start.isReady.value)
        assertEquals(listOf("guard", "rescue") + afterUnlock, steps)
    }

    @Test
    fun `the monitor also starts when the rescue is cancelled`() {
        isFailing = true
        rescue = { throw CancellationException("cancelled") }

        onMain(start::startAfterUnlock)

        waitForServices()
        assertEquals(listOf("guard", "rescue") + afterUnlock, steps)
    }

    @Test
    fun `after a release cut off the monitor starts with a notice if Couto is still the administrator`() {
        startServices = { recoverRelease(isDeviceOwner = true) }

        onMain(start::startAfterUnlock)
        waitForServices()

        assertEquals("monitor", steps.last())
        assertEquals(1, steps.count { it == "notice" })
        assertFalse("forget" in steps)
        assertEquals(ReleaseStatus.None, report.status.value)
    }

    @Test
    fun `after a release cut off when it had already left everything is forgotten and the monitor does not start`() {
        startServices = { recoverRelease(isDeviceOwner = false) }

        onMain(start::startAfterUnlock)
        assertTrue(runBlocking { withTimeoutOrNull(3_000) { start.isReady.first { it } } } == true)
        onMain {}
        onMain(start::startMonitor)

        assertEquals("forget", steps.last())
        assertFalse("monitor" in steps || "notice" in steps)
        assertEquals(ReleaseStatus.Done(setOf("video")), report.status.value)
    }

    @Test
    fun `a process that starts unlocked after a release cut off brings the monitor back if Couto is still the administrator`() {
        wasReleaseCutOff = true
        startServices = { recoverRelease(isDeviceOwner = true) }

        onMain(start::startWithProcess)

        assertEquals(listOf("guard", "services in main", "notice", "monitor"), steps)
        assertEquals(ReleaseStatus.None, report.status.value)
    }

    @Test
    fun `a process that starts unlocked after a release cut off does not bring the monitor back if Couto had already left`() {
        wasReleaseCutOff = true
        startServices = { recoverRelease(isDeviceOwner = false) }

        onMain(start::startWithProcess)

        assertEquals(listOf("guard", "services in main", "forget"), steps)
    }

    @Test
    fun `a process that starts unlocked without a release cut off leaves the monitor to its components`() {
        onMain(start::startWithProcess)

        assertEquals(listOf("guard", "services in main"), steps)
    }

    private val report by lazy {
        val test = TestStorage()
        ReleaseReport(test.open()).show(ReleaseStatus.Running)
        ReleaseReport(test.open())
    }

    private fun recoverRelease(isDeviceOwner: Boolean) {
        report.recover({ isDeviceOwner }, { setOf("video") }, onStillManaged = { steps += "notice" }, onReleased = { steps += "forget" })
        canManage = report.canManage(isDeviceOwner)
    }
}
