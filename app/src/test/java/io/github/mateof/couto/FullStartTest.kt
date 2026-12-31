package io.github.mateof.couto

import io.github.mateof.couto.update.waitForRescue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullStartTest {
    private val main = Executors.newSingleThreadExecutor { Thread(it, "main-thread") }
    private val steps = CopyOnWriteArrayList<String>()
    private val hasStartedServices = CountDownLatch(1)
    private val rescueCanEnd = CountDownLatch(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })
    private var isUnlocked = true
    private var isFailing = false
    private var rescue: suspend () -> Unit = { rescueCanEnd.await() }

    private val start = FullStart(
        scope = scope,
        main = main.asCoroutineDispatcher(),
        isUnlocked = { isUnlocked },
        installGuard = { steps += "guard" },
        isFailing = { isFailing },
        rescue = {
            steps += "rescue"
            rescue()
        },
        startServices = {
            steps += "services in ${Thread.currentThread().name.substringBefore(" @")}"
            hasStartedServices.countDown()
        },
    )

    @After
    fun close() {
        rescueCanEnd.countDown()
        main.shutdownNow()
    }

    private fun onMain(action: () -> Unit) = main.submit(action).get(2, TimeUnit.SECONDS)

    private fun waitForServices() = assertTrue(hasStartedServices.await(3, TimeUnit.SECONDS))

    @Test
    fun `without recent failures everything starts at once after the unlock`() {
        onMain(start::startAfterUnlock)

        assertEquals(listOf("guard", "services in main-thread"), steps)
    }

    @Test
    fun `after the unlock the rescue does not hold the main thread and the rest follows on it`() {
        isFailing = true

        onMain(start::startAfterUnlock)
        onMain { steps += "main is free" }
        assertEquals(1L, hasStartedServices.count)
        rescueCanEnd.countDown()
        waitForServices()

        assertEquals("guard", steps.first())
        assertEquals("services in main-thread", steps.last())
        assertEquals(setOf("guard", "rescue", "main is free", "services in main-thread"), steps.toSet())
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

        assertFalse(hasStartedServices.await(300, TimeUnit.MILLISECONDS))
        assertTrue(process.isAlive)
        rescueCanEnd.countDown()
        process.join(3_000)

        assertEquals(listOf("guard", "rescue", "services in process"), steps)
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

        assertEquals(listOf("guard", "rescue", "services in main-thread"), steps)
    }

    @Test
    fun `if the rescue fails halfway the rest starts anyway and only once`() {
        isFailing = true
        rescue = { error("The rescue broke") }

        onMain(start::startAfterUnlock)
        waitForServices()
        onMain(start::startAfterUnlock)

        assertEquals(listOf("guard", "rescue", "services in main-thread"), steps)
    }

    @Test
    fun `a component created before the unlock starts nothing and does not use up the start`() {
        isUnlocked = false
        onMain(start::startAfterUnlock)
        assertEquals(emptyList<String>(), steps)

        isUnlocked = true
        onMain(start::startAfterUnlock)

        assertEquals(listOf("guard", "services in main-thread"), steps)
    }
}
