package io.github.mateof.couto.engine

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test

class WarningsTest {
    private val video = WarningSubject.App("video")

    private fun run(vararg remaining: Duration): List<Int> {
        var issued = emptyMap<WarningSubject, Int>()
        return remaining.flatMap { time ->
            val update = nextWarnings(mapOf(video to time), issued)
            issued = update.issued
            update.due.map { it.minutes }
        }
    }

    @Test
    fun `it warns once at five minutes and once at one`() {
        assertEquals(listOf(5, 1), run(minutes(6), minutes(5), minutes(4), seconds(60), seconds(30)))
    }

    @Test
    fun `starting with less than a minute gives a single warning`() {
        assertEquals(listOf(1), run(seconds(50), seconds(20)))
    }

    @Test
    fun `a warning that starts late tells the time really left and does not repeat until one minute`() {
        assertEquals(listOf(2, 1), run(seconds(67), seconds(62), seconds(60)))
    }

    @Test
    fun `after more time is granted it warns again`() {
        assertEquals(listOf(1, 5), run(seconds(30), minutes(15), minutes(5)))
    }

    @Test
    fun `a limit that has already ended does not warn`() {
        assertEquals(emptyList<Int>(), run(Duration.ZERO))
    }
}
