package io.github.mateof.couto.monitor

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.data.usageFile
import io.github.mateof.couto.engine.ActivityChange
import io.github.mateof.couto.engine.RuleSet
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UsageMeterTest {
    private val test = TestStorage()
    private val log = TestLog()
    private val clock = TestClock()
    private val start = clock.wallMillis

    private fun meter() = UsageMeter(test.open().usageFile(), log, clock)

    private fun UsageMeter.measureAt(seconds: Long): Measurement {
        clock.wallMillis = start + seconds * 1000
        return measure(RuleSet(), null, setOf("home"), setOf("home"))
    }

    private fun opened(app: String, seconds: Long, change: ActivityChange = ActivityChange.RESUMED) {
        log.events += UsageEvent.Activity(start + seconds * 1000, app, "Main", change)
    }

    @Test
    fun `without access nothing is counted and the last known usage is kept`() {
        val meter = meter()
        meter.measureAt(0)
        opened("video", 10)
        meter.measureAt(40)
        log.hasAccess = false

        val measured = meter.measureAt(100)

        assertFalse(measured.hasAccess)
        assertEquals(Duration.ofSeconds(30), measured.usage.total)
    }

    @Test
    fun `when access comes back everything used meanwhile is counted`() {
        val meter = meter()
        meter.measureAt(0)
        log.hasAccess = false
        opened("video", 10)
        meter.measureAt(50)
        opened("video", 70, ActivityChange.PAUSED)
        opened("video", 70, ActivityChange.STOPPED)
        meter.measureAt(90)
        log.hasAccess = true

        val measured = meter.measureAt(100)

        assertEquals(Duration.ofSeconds(60), measured.usage.apps["video"])
        assertEquals(Duration.ofSeconds(60), measured.usage.total)
    }

    @Test
    fun `without access the usage of yesterday does not become the usage of today`() {
        val meter = meter()
        meter.measureAt(0)
        opened("video", 10)
        meter.measureAt(40)
        log.hasAccess = false

        val tomorrow = meter.measureAt(24 * 60 * 60)

        assertEquals(LocalDate.of(2026, 3, 11), tomorrow.usage.day)
        assertEquals(Duration.ZERO, tomorrow.usage.total)
    }

    @Test
    fun `a damaged record starts from zero and a full disk does not stop counting`() {
        test.damage("usage.json", test.main)
        test.disk.isFull = true
        val meter = meter()
        meter.measureAt(0)
        meter.save()
        opened("video", 10)

        assertEquals(Duration.ofSeconds(20), meter.measureAt(30).usage.total)
    }

    @Test
    fun `the usage survives the end of the process`() {
        meter().apply {
            measureAt(0)
            opened("video", 10)
            measureAt(40)
            save()
        }

        assertEquals(Duration.ofSeconds(50), meter().measureAt(60).usage.total)
    }
}

private class TestLog : UsageLog {
    override var hasAccess = true
    val events = mutableListOf<UsageEvent>()

    override fun between(fromMillis: Long, toMillis: Long) = events.filter { it.wallMillis in fromMillis..toMillis }
}

private class TestClock : DeviceClock {
    override var wallMillis = LocalDate.of(2026, 3, 10).atTime(17, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    override val offsetMillis = 0L
    override val elapsedMillis = 60_000L
    override val bootCount = 1
    override val isScreenOn = true
}
