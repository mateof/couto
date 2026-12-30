package io.github.mateof.couto.monitor

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.data.usageFile
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.ActivityChange
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.VisibleActivity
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
        return measure(RuleSet(), null, setOf("home"), setOf(VisibleActivity("home", "Main")))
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

    private fun turnedOnAgain(seconds: Long) {
        clock.bootCount++
        clock.startedAtMillis = start + seconds * 1000
    }

    private fun playingUntilTheLastSaveAt40() = meter().apply {
        measureAt(0)
        opened("video", 10)
        measureAt(40)
        save()
    }

    @Test
    fun `after a restart the usage not saved is counted from the log and the time turned off is not`() {
        playingUntilTheLastSaveAt40()
        log.events += UsageEvent.Power(start + 100_000)
        turnedOnAgain(seconds = 1_000)

        assertEquals(Duration.ofSeconds(90), meter().measureAt(1_010).usage.apps["video"])
    }

    @Test
    fun `an app opened and never closed before the restart does not count afterwards`() {
        playingUntilTheLastSaveAt40()
        log.events += UsageEvent.Power(start + 100_000)
        turnedOnAgain(seconds = 1_000)
        val meter = meter()
        meter.measureAt(1_010)

        val later = meter.measureAt(2_000)

        assertEquals(emptySet<String>(), later.visible)
        assertEquals(Duration.ofSeconds(90), later.usage.total)
    }

    @Test
    fun `apps used after the restart count too`() {
        playingUntilTheLastSaveAt40()
        log.events += UsageEvent.Power(start + 100_000)
        turnedOnAgain(seconds = 1_000)
        opened("video", 1_020)

        assertEquals(Duration.ofSeconds(100), meter().measureAt(1_030).usage.apps["video"])
    }

    @Test
    fun `with two restarts since the last save the time turned off between them does not count`() {
        playingUntilTheLastSaveAt40()
        log.events += UsageEvent.Power(start + 100_000)
        log.events += UsageEvent.Power(start + 500_000)
        opened("chat", 510)
        log.events += UsageEvent.Power(start + 520_000)
        turnedOnAgain(seconds = 1_000)

        val usage = meter().measureAt(1_010).usage

        assertEquals(Duration.ofSeconds(90), usage.apps["video"])
        assertEquals(Duration.ofSeconds(100), usage.total)
    }

    @Test
    fun `when Android could not write the shutdown nothing opened before stays open`() {
        playingUntilTheLastSaveAt40()
        turnedOnAgain(seconds = 1_000)
        val meter = meter()
        val measured = meter.measureAt(1_010)

        assertEquals(emptySet<String>(), measured.visible)
        assertEquals(measured.usage.total, meter.measureAt(2_000).usage.total)
    }

    @Test
    fun `with a full disk the usage is still saved`() {
        val meter = meter()
        meter.measureAt(0)
        meter.save()
        test.disk.isFull = true
        opened("video", 10)
        meter.measureAt(40)
        meter.save()

        assertEquals(Duration.ofSeconds(30), test.open().usageFile().read().valueOrNull()?.usage?.total)
    }

    @Test
    fun `Settings or a second launcher beside a game do not stop its time and going home does`() {
        val meter = meter()
        meter.measureAt(0)
        opened("game", 10)
        opened("settings", 20)
        opened("second launcher", 30)
        assertEquals(Duration.ofSeconds(40), meter.measureAt(50).usage.apps["game"])

        opened("home", 60)

        assertEquals(Duration.ofSeconds(50), meter.measureAt(100).usage.apps["game"])
    }

    @Test
    fun `the day that ends is told with everything used until midnight`() {
        val ended = mutableListOf<DailyUsage>()
        val meter = UsageMeter(test.open().usageFile(), log, clock, ended::add)
        val untilMidnight = Duration.ofHours(7).seconds
        clock.wallMillis = start
        fun measureAt(seconds: Long) {
            clock.wallMillis = start + seconds * 1000
            meter.measure(RuleSet(), null, setOf("home"), emptySet())
        }
        measureAt(untilMidnight - 60)
        opened("video", untilMidnight - 40)
        measureAt(untilMidnight - 10)
        assertEquals(emptyList<DailyUsage>(), ended)

        measureAt(untilMidnight + 30)

        assertEquals(LocalDate.of(2026, 3, 10), ended.single().day)
        assertEquals(Duration.ofSeconds(40), ended.single().total)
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
    var startedAtMillis = wallMillis - 60_000
    override val elapsedMillis: Long
        get() = wallMillis - startedAtMillis
    override var bootCount = 1
    override val isScreenOn = true
}
