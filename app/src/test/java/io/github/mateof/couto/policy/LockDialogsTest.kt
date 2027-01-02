package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class LockDialogsTest {
    @Test
    fun `the settings are not allowed during the lock although they also answer the open with menu`() {
        assertEquals(
            setOf("permissions", "android"),
            dialogsAllowedWhileLocked(setOf("permissions"), choosers = setOf("android", "settings"), settings = setOf("settings")),
        )
    }

    @Test
    fun `the permission dialog stays although the same app also has the settings`() {
        assertEquals(
            setOf("settings", "android"),
            dialogsAllowedWhileLocked(setOf("settings"), choosers = setOf("android", "settings"), settings = setOf("settings")),
        )
    }
}
