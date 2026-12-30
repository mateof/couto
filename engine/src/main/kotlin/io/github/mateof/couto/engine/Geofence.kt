package io.github.mateof.couto.engine

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_METERS = 6_371_000.0

data class Zone(val id: String, val latitude: Double, val longitude: Double, val radiusMeters: Int) {
    init {
        require(radiusMeters in 100..50_000)
    }
}

data class LocationFix(val latitude: Double, val longitude: Double, val accuracyMeters: Double)

data class ZoneUpdate(
    val inside: Set<String>,
    val entered: Set<String> = emptySet(),
    val left: Set<String> = emptySet(),
)

fun updateZones(zones: List<Zone>, inside: Set<String>, fix: LocationFix): ZoneUpdate {
    val now = zones.filter { isInside(it, fix, wasInside = it.id in inside) }.map { it.id }.toSet()
    val existing = zones.map { it.id }.toSet()
    return ZoneUpdate(inside = now, entered = now - inside, left = (inside intersect existing) - now)
}

fun distanceMeters(fromLatitude: Double, fromLongitude: Double, toLatitude: Double, toLongitude: Double): Double {
    val halfLatitude = Math.toRadians(toLatitude - fromLatitude) / 2
    val halfLongitude = Math.toRadians(toLongitude - fromLongitude) / 2
    val chord = sin(halfLatitude).pow(2) +
        cos(Math.toRadians(fromLatitude)) * cos(Math.toRadians(toLatitude)) * sin(halfLongitude).pow(2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(chord))
}

private fun isInside(zone: Zone, fix: LocationFix, wasInside: Boolean): Boolean {
    val distance = distanceMeters(zone.latitude, zone.longitude, fix.latitude, fix.longitude)
    return when {
        distance + fix.accuracyMeters <= zone.radiusMeters -> true
        distance - fix.accuracyMeters > zone.radiusMeters -> false
        else -> wasInside
    }
}
