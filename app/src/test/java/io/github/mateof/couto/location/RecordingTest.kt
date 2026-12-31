package io.github.mateof.couto.location

import io.github.mateof.couto.engine.Position
import io.github.mateof.couto.engine.TrackSampler
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingTest {
    private val start = Instant.parse("2026-03-10T17:00:00Z")

    private fun at(seconds: Long, accuracy: Int = 10) = Position(start.plusSeconds(seconds), 42.0 + seconds / 1_000.0, -8.0, accuracy)

    private fun waitUntil(condition: () -> Boolean) {
        repeat(500) { if (condition()) return else Thread.sleep(10) }
        throw AssertionError("It did not happen in time")
    }

    @Test
    fun `turning the screen on asks for positions more often without waiting for the next one`() = runBlocking {
        val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val asked = CopyOnWriteArrayList<Duration>()
        val kept = CopyOnWriteArrayList<Position>()
        val positions = List(2) { Channel<Position>(Channel.UNLIMITED) }
        var isInteractive = false
        val recording = launch(Dispatchers.Default) {
            TrackSampler(Duration.ofMinutes(1)).record({ positions[asked.apply { add(it) }.size - 1].consumeAsFlow() }, refreshes, { isInteractive }, { start }, kept::add)
        }
        waitUntil { asked.size == 1 && refreshes.subscriptionCount.value == 1 }

        isInteractive = true
        refreshes.emit(Unit)
        waitUntil { asked.size == 2 }
        listOf(at(0), at(5), at(60)).forEach { positions[1].send(it) }
        waitUntil { kept.size == 2 }

        recording.cancel()
        assertEquals(listOf(Duration.ofMinutes(5), Duration.ofMinutes(1)), asked)
        assertEquals(listOf(at(0), at(60)), kept)
    }

    @Test
    fun `the first good position is enough and otherwise the most exact one before the time runs out`() = runBlocking {
        assertEquals(at(1, 50), flowOf(at(0, 900), at(1, 50), at(2, 5)).best(longestWaitMillis = 5_000))
        val vague = flow {
            listOf(at(0, 900), at(1, 80), at(2, 300)).forEach { emit(it) }
            delay(60_000)
        }
        assertEquals(at(1, 80), vague.best(longestWaitMillis = 200))
        assertNull(flow<Position> { delay(60_000) }.best(longestWaitMillis = 50))
    }
}
