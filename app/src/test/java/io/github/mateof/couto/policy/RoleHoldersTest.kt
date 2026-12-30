package io.github.mateof.couto.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoleHoldersTest {
    @Test
    fun `the active one is never paused although a system one is ready`() {
        assertEquals(setOf("other"), RoleHolders(active = "other", system = setOf("system")).needed)
    }

    @Test
    fun `without a system one only the active one is kept or all of them when none is active`() {
        val holders = RoleHolders(active = "one", system = emptySet(), others = setOf("one", "two"))

        assertEquals(setOf("one"), holders.needed)
        assertEquals(setOf("one", "two"), holders.copy(active = null).needed)
    }

    @Test
    fun `the only one there is counts because only the system ones are essential`() {
        assertEquals(emptySet<String>(), RoleHolders(active = "other", system = emptySet(), others = setOf("other")).system)
    }

    @Test
    fun `a voice only input method is not a keyboard that can replace another`() {
        assertFalse(canType(listOf("voice")))
        assertTrue(canType(listOf("voice", "keyboard")))
        assertTrue(canType(emptyList()))
    }

    @Test
    fun `it is replaced only when blocked and when there is a system one that Android lets choose`() {
        val holders = RoleHolders(active = "other", system = setOf("system"))

        assertEquals("system", holders.replacementFor(setOf("other")))
        assertNull(holders.replacementFor(setOf("game")))
        assertNull(holders.copy(canChange = false).replacementFor(setOf("other")))
        assertNull(holders.copy(system = emptySet()).replacementFor(setOf("other")))
    }
}
