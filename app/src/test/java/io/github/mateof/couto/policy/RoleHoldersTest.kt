package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class RoleHoldersTest {
    @Test
    fun `an app chosen by the child as keyboard is not essential while a system one is ready`() {
        assertEquals(setOf("system"), RoleHolders(active = "game", system = setOf("system")).essential)
    }

    @Test
    fun `the only one there is stays essential`() {
        assertEquals(setOf("other"), RoleHolders(active = "other", system = emptySet()).essential)
    }

    @Test
    fun `an active one that Couto cannot change stays essential so calls keep working`() {
        val dialer = RoleHolders(active = "other", system = setOf("system"), canChange = false)

        assertEquals(setOf("system", "other"), dialer.essential)
    }

    @Test
    fun `without any there is nothing essential`() {
        assertEquals(emptySet<String>(), RoleHolders(active = null, system = emptySet()).essential)
    }
}
