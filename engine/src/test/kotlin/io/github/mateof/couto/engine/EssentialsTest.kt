package io.github.mateof.couto.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class EssentialsTest {
    private val essential = setOf("dialer", "settings")

    @Test
    fun `an essential app is never suspended even when a rule asks for it`() {
        val plan = planSuspension(setOf("dialer", "game"), essential)

        assertEquals(setOf("game"), plan.packages)
        assertEquals(setOf("dialer"), plan.protectedPackages)
    }

    @Test
    fun `apps that are not essential are suspended without reporting anything`() {
        val plan = planSuspension(setOf("game", "video"), essential)

        assertEquals(setOf("game", "video"), plan.packages)
        assertEquals(emptySet<String>(), plan.protectedPackages)
    }

    @Test
    fun `asking only for essential apps suspends nothing`() {
        val plan = planSuspension(essential, essential)

        assertEquals(emptySet<String>(), plan.packages)
        assertEquals(essential, plan.protectedPackages)
    }
}
