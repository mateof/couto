package io.github.mateof.couto

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartWiringTest {
    private fun source(name: String) = File("src/main/java/io/github/mateof/couto/$name").readText()

    @Test
    fun `whoever opens the state first ends the locked boot`() {
        assertTrue(".also(lockedBoot.work::handOver)" in source("CoutoApp.kt"))
        assertTrue("lockedBoot.work.continueWith(alarm, isLost = !isLockReleased)" in source("CoutoApp.kt"))
        assertTrue("LockedBoot(this, storage, speaker, scope)" in source("CoutoApp.kt") && "Alarm(store, speaker," in source("CoutoApp.kt"))
        assertTrue("forgetStates(store, storage, lockedBoot.data)" in source("CoutoApp.kt"))
    }

    @Test
    fun `the start knows whether a release was cut off`() {
        assertTrue("wasReleaseCutOff = { releaseReport.wasInterrupted }," in source("CoutoApp.kt"))
    }

    @Test
    fun `every component asks for the monitor through the start that waits for the rescue`() {
        assertTrue("fun startIfDeviceOwner(context: Context) = context.couto.startMonitor()" in source("monitor/MonitorService.kt"))
        val direct = File("src/main/java").walk().filter { it.isFile && "MonitorService.start(" in it.readText() }.map(File::getName)
        assertTrue(direct.toList() == listOf("CoutoApp.kt"))
    }

    @Test
    fun `the monitor service asks for its policies in the thread that releases the device and before the first check`() {
        assertTrue("releaseThread = couto.monitor.dispatcher," in source("monitor/MonitorService.kt"))
        assertTrue("app.scope.launch(app.monitor.dispatcher)" in source("control/ParentControl.kt"))
        assertTrue("canManage = { couto.releaseReport.canManage(DeviceOwner(this).isActive) }," in source("monitor/MonitorService.kt"))
        val onCreate = source("monitor/MonitorService.kt").substringAfter("override fun onCreate() {").substringBefore("override fun onDestroy()")
        assertTrue("ownerPolicies().applySoon()" in onCreate)
        assertFalse(listOf("grantOwnPermissions", "BaseRestrictions", "evaluateSoon").any(onCreate::contains))
    }

    @Test
    fun `the lock screen and the main screen open neither the state nor the monitor before Couto is ready`() {
        listOf("lock/LockActivity.kt", "MainActivity.kt").forEach {
            val beforeReady = source(it).substringAfter("private fun Content() {").substringBefore("if (!isReady)", "couto.store")
            assertFalse(it, listOf("couto.store", "couto.monitor", "couto.alarm", "locationNotices(").any(beforeReady::contains))
        }
        assertTrue("if (couto.isReady.value) couto.alarm.endQuiet()" in source("lock/LockActivity.kt"))
        assertTrue("couto.isReady.first { it }\n                refresh()" in source("MainActivity.kt"))
    }

    @Test
    fun `the lock screen leaves the lock before the rest is undone and clears the remains outside the main thread`() {
        val activity = source("lock/LockActivity.kt")
        val leaving = activity.substringAfter("fun leavingLockTask(")
        assertTrue(leaving.indexOf("leaveLockTask()") in 0 until leaving.indexOf("action()"))
        assertTrue("if (!isLeaving && " in activity)
        assertTrue("withContext(couto.monitor.dispatcher) { screenLock.clearRemains() }" in activity)
        val afterClearing = activity.substringAfter("{ screenLock.clearRemains() }").trim()
        assertTrue(afterClearing.startsWith("if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch"))
        assertTrue("ScreenLock(this).showIfComplete()" in source("monitor/MonitorService.kt"))
    }
}
