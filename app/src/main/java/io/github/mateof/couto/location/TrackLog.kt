package io.github.mateof.couto.location

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.objects
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.trebello.Outgoing
import io.github.mateof.couto.trebello.TRACK
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject

private const val FILES = 8 * 24
private const val MOST_POINTS = 600
private val kept = Duration.ofDays(7)

private data class TrackHour(val hour: LocalDateTime, val points: List<Position>, val isSent: Boolean = false)

class TrackLog(private val storage: Storage, private val zone: () -> ZoneId) {
    private val files = List(FILES) { storage.file("track-$it.json", Format(TrackHour::toJson, JSONObject::toTrackHour), usesReserve = false) }
    private val hours = files.map { it.read().valueOrNull() }.toMutableList()

    val last: Position?
        @Synchronized get() = hours.filterNotNull().flatMap { it.points }.maxByOrNull { it.at }

    val hasWaiting: Boolean
        @Synchronized get() = hours.any { it?.isSent == false }

    @Synchronized
    fun add(position: Position) {
        val hour = position.at.atZone(zone()).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val index = Math.floorMod(hour.toEpochSecond(ZoneOffset.UTC) / Duration.ofHours(1).seconds, FILES)
        val points = hours[index]?.takeIf { it.hour == hour }?.points.orEmpty()
        if (points.any { it.at == position.at }) return
        save(index, TrackHour(hour, (points + position).sortedBy { it.at }.takeLast(MOST_POINTS)))
    }

    @Synchronized
    fun waiting(): List<Outgoing> = hours.filterNotNull().filterNot { it.isSent }.sortedByDescending { it.hour }.map { it.toOutgoing() }

    @Synchronized
    fun settle(settled: Collection<Outgoing>) {
        hours.forEachIndexed { index, hour ->
            if (hour != null && !hour.isSent && hour.toOutgoing() in settled) save(index, hour.copy(isSent = true))
        }
    }

    @Synchronized
    fun forgetOld(now: Instant) {
        hours.forEachIndexed { index, hour -> if (hour != null && hour.points.last().at.isBefore(now - kept)) forget(index) }
    }

    @Synchronized
    fun clear() = hours.forEachIndexed { index, hour -> if (hour != null) forget(index) }

    private fun save(index: Int, hour: TrackHour) {
        hours[index] = hour
        if (storage.hasRoom || files[index].exists) files[index].save(hour)
    }

    private fun forget(index: Int) {
        hours[index] = null
        files[index].delete()
    }
}

fun Position.toPanelJson(): JSONObject = JSONObject()
    .put("en", at.toEpochMilli())
    .put("lat", latitude)
    .put("lon", longitude)
    .put("precision", accuracyMeters)

private fun TrackHour.toOutgoing() = Outgoing(
    collection = TRACK,
    key = hour.toString().substringBefore(":"),
    data = JSONObject().put("dia", hour.toLocalDate().toString()).put("puntos", JSONArray(points.map { it.toPanelJson() })).toString(),
)

private fun TrackHour.toJson() = JSONObject()
    .put("hour", hour.toString())
    .put("points", JSONArray(points.map { it.toPanelJson() }))
    .put("isSent", isSent)

private fun JSONObject.toTrackHour() = TrackHour(
    hour = LocalDateTime.parse(getString("hour")),
    points = objects("points").map { it.toPosition() }.ifEmpty { throw NoSuchElementException("points") },
    isSent = getBoolean("isSent"),
)

private fun JSONObject.toPosition() = Position(Instant.ofEpochMilli(getLong("en")), getDouble("lat"), getDouble("lon"), getInt("precision"))
