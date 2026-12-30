package io.github.mateof.couto.policy

import io.github.mateof.couto.engine.VisibleActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchersTest {
    private val system = HomeActivity(VisibleActivity("launcher", "Home"))
    private val second = HomeActivity(VisibleActivity("second", "Home"))
    private val settings = HomeActivity(VisibleActivity("settings", "FallbackHome"), priority = -1000)

    private fun launchers(active: HomeActivity?, system: List<HomeActivity> = listOf(this.system)) =
        Launchers(active, system, installed = system + second + settings)

    @Test
    fun `only the home screen in use is home and not a second launcher nor Settings`() {
        assertEquals(setOf(system.activity), launchers(active = system).homes())
        assertEquals(setOf(second.activity), launchers(active = second).homes())
    }

    @Test
    fun `while Android asks which launcher to use the system one is home`() {
        val chooser = HomeActivity(VisibleActivity("android", "ResolverActivity"))

        listOf(chooser, settings, null).forEach { assertEquals(setOf(system.activity), launchers(active = it).homes()) }
    }

    @Test
    fun `Settings is not a launcher that could be left as the only one`() {
        assertEquals(setOf("second"), launchers(active = system).holders().others)
        assertEquals(setOf("second"), launchers(active = null, system = emptyList()).holders().needed)
    }

    @Test
    fun `the only launcher left is kept usable but still counts`() {
        val holders = launchers(active = second, system = emptyList()).holders()

        assertEquals(setOf("second"), holders.needed)
        assertEquals(emptySet<String>(), holders.system)
    }
}
