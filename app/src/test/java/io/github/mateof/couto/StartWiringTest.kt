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
    fun `unlocking leaves the lock before closing its screen so that Android does not keep its own notice pinned`() {
        val steps = source("lock/ScreenLock.kt").substringAfter("override fun deactivate() {").substringBefore("private fun packagesFor")
        val order = listOf(
            "LockActivity.leavingLockTask {",
            "clearPackagePersistentPreferredActivities",
            "setLockTaskPackages(owner.admin, emptyArray())",
            "COMPONENT_ENABLED_STATE_DISABLED",
        ).map(steps::indexOf)
        assertTrue(order.toString(), order.first() >= 0 && order == order.sorted())
        val leaving = source("lock/LockActivity.kt").substringAfter("fun leavingLockTask(")
        assertTrue(leaving.indexOf("leaveLockTask()") in 0 until leaving.indexOf("action()"))
        assertTrue("if (!isLeaving && " in source("lock/LockActivity.kt"))
    }

    @Test
    fun `the settings are not open during the lock although they also answer the open with menu`() {
        val dialogs = source("policy/EssentialPackages.kt").substringAfter("fun systemDialogs()").substringBefore("private fun telephony")
        assertTrue("-\n            packageManager.systemHandlersOf(Intent(Settings.ACTION_SETTINGS))" in dialogs)
    }

    @Test
    fun `a lock that a restart left half removed is removed instead of opening its screen over and over`() {
        val onResume = source("lock/LockActivity.kt").substringAfter("override fun onResume() {").substringBefore("override fun onStop()")
        val order = listOf("if (screenLock.isActive) return enterLockTask()", "screenLock.forgetHalfSavedLock()", "finishAndRemoveTask()").map(onResume::indexOf)
        assertTrue(order.toString(), order.first() >= 0 && order == order.sorted())
        assertTrue("if (owner.isActive) deactivate() else setLockActivityState(" in source("lock/ScreenLock.kt"))
    }

    @Test
    fun `a lock that a restart left without its screen does not count as locked`() {
        val lock = source("lock/ScreenLock.kt")
        assertTrue("isActive && isLockActivityEnabled && owner.policies.getLockTaskPackages(" in lock)
        assertTrue("val wasActive = isActive && isLockActivityEnabled" in lock)
    }
}
