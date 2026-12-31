package io.github.mateof.couto.policy

import io.github.mateof.couto.data.ReleaseReport
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.data.TestStorage
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OwnerPoliciesTest {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "couto-monitor") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val report = ReleaseReport(TestStorage().open())
    private val done = CopyOnWriteArrayList<String>()
    private val usualHandler = Thread.getDefaultUncaughtExceptionHandler()

    @Volatile private var isDeviceOwner = true
    @Volatile private var isSetUp = true
    private var grant = {}
    private val policies = OwnerPolicies(
        scope = scope,
        releaseThread = worker.asCoroutineDispatcher(),
        canManage = { report.canManage(isDeviceOwner) },
        isSetUp = { isSetUp },
        grantPermissions = {
            grant()
            done += "permissions"
        },
        applyRestrictions = { done += "restrictions" },
    )

    @After
    fun close() {
        Thread.setDefaultUncaughtExceptionHandler(usualHandler)
        scope.cancel()
        worker.shutdownNow()
    }

    private fun settle() = worker.submit {}.get(3, TimeUnit.SECONDS)

    private fun whileTheThreadIsBusy(action: () -> Unit) {
        val canGoOn = CountDownLatch(1)
        worker.submit { canGoOn.await() }
        action()
        canGoOn.countDown()
        settle()
    }

    @Test
    fun `whoever asks does not wait and the permissions come before the restrictions and the next check`() {
        whileTheThreadIsBusy {
            policies.applySoon()
            worker.submit { done += "check" }
            assertEquals(emptyList<String>(), done)
        }

        assertEquals(listOf("permissions", "restrictions", "check"), done)
    }

    @Test
    fun `a phone that is not set up yet gets the permissions without the restrictions`() {
        isSetUp = false

        policies.applySoon()
        settle()

        assertEquals(listOf("permissions"), done)
    }

    @Test
    fun `a release that starts before its turn leaves nothing applied`() {
        whileTheThreadIsBusy {
            policies.applySoon()
            report.show(ReleaseStatus.Running)
        }

        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `after the release nothing is applied and nothing fails`() {
        whileTheThreadIsBusy {
            worker.submit {
                isDeviceOwner = false
                report.show(ReleaseStatus.Done())
            }
            policies.applySoon()
        }

        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `a release that arrives halfway undoes the restrictions once they are all applied`() {
        val isGranting = CountDownLatch(1)
        val canGrant = CountDownLatch(1)
        grant = {
            isGranting.countDown()
            canGrant.await()
        }
        policies.applySoon()
        isGranting.await(3, TimeUnit.SECONDS)

        report.show(ReleaseStatus.Running)
        worker.submit { done += "released" }
        canGrant.countDown()
        settle()

        assertEquals(listOf("permissions", "restrictions", "released"), done)
    }

    @Test
    fun `a policy that Android rejects reaches the crash guard`() {
        val caught = CompletableFuture<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> caught.complete(error) }
        val rejection = SecurityException("not allowed")
        grant = { throw rejection }

        policies.applySoon()

        assertSame(rejection, caught.get(3, TimeUnit.SECONDS))
        assertEquals(emptyList<String>(), done)
    }
}
