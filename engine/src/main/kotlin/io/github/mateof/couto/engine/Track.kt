package io.github.mateof.couto.engine

import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

val usualTrackInterval: Duration = Duration.ofMinutes(1)

data class Tracking(val id: String, val every: Duration)

data class Position(val at: Instant, val latitude: Double, val longitude: Double, val accuracyMeters: Int) {
    fun metersTo(other: Position): Double {
        val latitudes = Math.toRadians(other.latitude - latitude)
        val longitudes = Math.toRadians(other.longitude - longitude)
        val chord = sin(latitudes / 2).pow(2) +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(longitudes / 2).pow(2)
        return 2 * EARTH_METERS * asin(sqrt(chord.coerceAtMost(1.0)))
    }

    private companion object {
        const val EARTH_METERS = 6_371_000.0
    }
}

class TrackSampler(private val every: Duration) {
    private val shortestGap = every.multipliedBy(4).dividedBy(5)
    private var last: Position? = null
    private var movedAt: Instant? = null

    fun interval(isInteractive: Boolean, now: Instant): Duration =
        if (isInteractive || isMoving(now)) every else maxOf(every, whileResting)

    fun keep(position: Position): Boolean {
        val previous = last
        val isWorthKeeping = previous == null || isWorthKeeping(previous, position)
        if (isWorthKeeping) last = position
        return isWorthKeeping
    }

    private fun isWorthKeeping(previous: Position, position: Position): Boolean {
        val gap = Duration.between(previous.at, position.at)
        if (!gap.isNegative && gap < shortestGap) return false
        val hasMoved = previous.metersTo(position) > maxOf(SHORTEST_MOVE_METERS, previous.accuracyMeters, position.accuracyMeters)
        if (hasMoved) movedAt = position.at
        val isMuchMoreExact = previous.accuracyMeters > SHORTEST_MOVE_METERS && position.accuracyMeters * 2 <= previous.accuracyMeters
        return hasMoved || isMuchMoreExact || gap.isNegative || gap >= whileStill
    }

    private fun isMoving(now: Instant) = movedAt?.let { now.isBefore(it + stillMovingFor) } == true

    private companion object {
        const val SHORTEST_MOVE_METERS = 25
        val whileResting: Duration = Duration.ofMinutes(5)
        val whileStill: Duration = Duration.ofMinutes(15)
        val stillMovingFor: Duration = Duration.ofMinutes(5)
    }
}
