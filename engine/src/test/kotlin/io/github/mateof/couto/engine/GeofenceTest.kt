package io.github.mateof.couto.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GeofenceTest {
    private val home = Zone("home", latitude = 42.8806, longitude = -8.5448, radiusMeters = 200)

    private fun fix(metersNorth: Double, accuracy: Double = 10.0) =
        LocationFix(home.latitude + metersNorth / 111_195.0, home.longitude, accuracy)

    @Test
    fun `distance between two known cities is right`() {
        val distance = distanceMeters(42.8806, -8.5448, 43.3623, -8.4115)

        assertEquals(54_600.0, distance, 300.0)
    }

    @Test
    fun `entering and leaving are reported once`() {
        val inside = updateZones(listOf(home), emptySet(), fix(50.0))
        val still = updateZones(listOf(home), inside.inside, fix(60.0))
        val outside = updateZones(listOf(home), still.inside, fix(400.0))

        assertEquals(setOf("home"), inside.entered)
        assertEquals(ZoneUpdate(setOf("home")), still)
        assertEquals(setOf("home"), outside.left)
    }

    @Test
    fun `a position too imprecise to decide changes nothing`() {
        assertEquals(ZoneUpdate(setOf("home")), updateZones(listOf(home), setOf("home"), fix(250.0, accuracy = 100.0)))
        assertEquals(ZoneUpdate(emptySet()), updateZones(listOf(home), emptySet(), fix(150.0, accuracy = 100.0)))
    }

    @Test
    fun `a deleted zone is forgotten without a notice`() {
        assertEquals(ZoneUpdate(emptySet()), updateZones(emptyList(), setOf("home"), fix(0.0)))
    }

    @Test
    fun `the radius must be between 100 m and 50 km`() {
        assertThrows(IllegalArgumentException::class.java) { home.copy(radiusMeters = 99) }
        assertThrows(IllegalArgumentException::class.java) { home.copy(radiusMeters = 50_001) }
    }
}
