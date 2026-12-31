package io.github.mateof.couto.policy

import android.app.admin.DevicePolicyManager
import android.os.UserManager
import android.view.WindowManager
import io.github.mateof.couto.MainActivity
import io.github.mateof.couto.ProtectedActivity
import io.github.mateof.couto.lock.LOCK_FEATURES
import io.github.mateof.couto.lock.LimitActivity
import io.github.mateof.couto.lock.LockActivity
import io.github.mateof.couto.lockedboot.LostBeforeUnlockActivity
import io.github.mateof.couto.protectionFlags
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectionsTest {
    @Test
    fun `a locked phone does not let apps open others in the same task`() {
        val blockStart = DevicePolicyManager.LOCK_TASK_FEATURE_BLOCK_ACTIVITY_START_IN_TASK

        assertEquals(blockStart, LOCK_FEATURES and blockStart)
    }

    @Test
    fun `a locked phone can always show where to type its own PIN`() {
        val keyguard = DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD

        assertEquals(keyguard, LOCK_FEATURES and keyguard)
    }

    @Test
    fun `no app can draw over the PIN and only the published version closes adb`() {
        listOf(true, false).forEach { assertTrue(UserManager.DISALLOW_CREATE_WINDOWS in restrictionsFor(it)) }
        assertTrue(UserManager.DISALLOW_DEBUGGING_FEATURES in restrictionsFor(isDebugBuild = false))
        assertFalse(UserManager.DISALLOW_DEBUGGING_FEATURES in restrictionsFor(isDebugBuild = true))
    }

    @Test
    fun `the published version forbids screenshots in every screen`() {
        val published = File("src/main/res/values/bools.xml").readText()

        assertTrue("<bool name=\"allow_screenshots\">false</bool>" in published)
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, protectionFlags(allowsScreenshots = false))
        listOf(MainActivity::class.java, LockActivity::class.java, LimitActivity::class.java, LostBeforeUnlockActivity::class.java).forEach {
            assertTrue(it.name, ProtectedActivity::class.java.isAssignableFrom(it))
        }
    }
}
