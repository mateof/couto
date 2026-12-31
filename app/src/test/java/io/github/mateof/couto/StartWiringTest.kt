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
    fun `every component asks for the monitor through the start that waits for the rescue`() {
        assertTrue("fun startIfDeviceOwner(context: Context) = context.couto.startMonitor()" in source("monitor/MonitorService.kt"))
        val direct = File("src/main/java").walk().filter { it.isFile && "MonitorService.start(" in it.readText() }.map(File::getName)
        assertTrue(direct.toList() == listOf("CoutoApp.kt"))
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
}
