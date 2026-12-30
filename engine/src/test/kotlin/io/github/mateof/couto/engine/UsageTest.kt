package io.github.mateof.couto.engine

import java.time.Duration
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    private val today = LocalDate.of(2026, 3, 10)
    private val nothing = DailyUsage(today)

    private fun use(
        usage: DailyUsage,
        duration: Duration,
        visible: Set<String>,
        rules: RuleSet = RuleSet(),
        extra: ExtraTime? = null,
        essential: Set<String> = setOf("launcher"),
    ) = accountUsage(usage, tuesday, tuesday + duration, visible, rules, extra, essential)

    @Test
    fun `one minute of split screen adds one minute to each app and one to the total`() {
        val usage = use(nothing, minutes(1), setOf("video", "chat"))

        assertEquals(minutes(1), usage.total)
        assertEquals(mapOf("video" to minutes(1), "chat" to minutes(1)), usage.apps)
    }

    @Test
    fun `essential apps do not count`() {
        assertEquals(nothing, use(nothing, minutes(10), setOf("launcher")))
    }

    @Test
    fun `apps that are always allowed are measured but do not spend the total`() {
        val usage = use(nothing, minutes(10), setOf("reader"), RuleSet(apps = mapOf("reader" to AppAccess.ALWAYS)))

        assertEquals(Duration.ZERO, usage.total)
        assertEquals(minutes(10), usage.apps["reader"])
    }

    @Test
    fun `usage starts again at midnight`() {
        val usage = accountUsage(
            DailyUsage(today, total = minutes(50), apps = mapOf("video" to minutes(50)), totalExtra = minutes(5)),
            at("2026-03-10T23:58"),
            at("2026-03-11T00:03"),
            setOf("video"),
            RuleSet(),
            null,
            emptySet(),
        )

        assertEquals(DailyUsage(LocalDate.of(2026, 3, 11), minutes(3), mapOf("video" to minutes(3))), usage)
    }

    @Test
    fun `the day that ends is told with its whole usage`() {
        val ended = mutableListOf<DailyUsage>()

        accountUsage(
            DailyUsage(tuesday.toLocalDate()), at("2026-03-10T23:59"), at("2026-03-11T00:02"), setOf("video"), RuleSet(), null, emptySet(), ended::add,
        )

        assertEquals(listOf(DailyUsage(tuesday.toLocalDate(), minutes(1), mapOf("video" to minutes(1)))), ended)
    }

    @Test
    fun `only what was granted today is added to the extra time of today`() {
        val given = ExtraTime(today, total = minutes(15))
        val grants = listOf(
            TimeGrant("a", tuesday.toInstant(), null, minutes(10)),
            TimeGrant("b", tuesday.toInstant(), "video", minutes(5)),
            TimeGrant("c", tuesday.minusDays(1).toInstant(), null, minutes(60)),
        )

        assertEquals(ExtraTime(today, minutes(25), mapOf("video" to minutes(5))), given.with(grants, tuesday))
        assertEquals(given, given.with(grants, tuesday.plusDays(1)))
        assertEquals(null, null.with(emptyList(), tuesday))
    }

    @Test
    fun `extra time is spent only after the ordinary time runs out`() {
        val rules = RuleSet(appLimits = mapOf("video" to everyDay(10)))
        val extra = ExtraTime(today, apps = mapOf("video" to minutes(15)))

        val usage = use(DailyUsage(today, minutes(8), mapOf("video" to minutes(8))), minutes(5), setOf("video"), rules, extra)

        assertEquals(minutes(13), usage.apps["video"])
        assertEquals(mapOf("video" to minutes(3)), usage.appExtra)
    }

    @Test
    fun `an app running on its own extra time does not spend the extra time of the total`() {
        val rules = RuleSet(totalLimit = everyDay(60), appLimits = mapOf("video" to everyDay(10)))
        val extra = ExtraTime(today, total = minutes(20), apps = mapOf("video" to minutes(15)))
        val spent = DailyUsage(today, minutes(60), mapOf("video" to minutes(10)))

        val usage = use(spent, minutes(5), setOf("video"), rules, extra)

        assertEquals(Duration.ZERO, usage.totalExtra)
        assertEquals(minutes(5), usage.appExtra["video"])
    }

    @Test
    fun `extra time of another day is ignored`() {
        val budget = Budget(
            RuleSet(totalLimit = everyDay(60)),
            DailyUsage(today, total = minutes(60)),
            ExtraTime(today.minusDays(1), total = minutes(30)),
        )

        assertEquals(Duration.ZERO, budget.totalRemaining)
    }

    @Test
    fun `extra time adds exactly what was granted even if the app went over its limit`() {
        val budget = Budget(
            RuleSet(appLimits = mapOf("video" to everyDay(60))),
            DailyUsage(today, minutes(90), mapOf("video" to minutes(90))),
            ExtraTime(today, apps = mapOf("video" to minutes(15))),
        )

        assertEquals(minutes(15), budget.remaining("video"))
    }

    @Test
    fun `weekend and weekday limits are different and one can be missing`() {
        val limit = DailyLimit(weekdayMinutes = 60, weekendMinutes = null)

        assertEquals(minutes(60), limit.on(LocalDate.of(2026, 3, 13)))
        assertEquals(null, limit.on(LocalDate.of(2026, 3, 14)))
        assertEquals(null, limit.on(LocalDate.of(2026, 3, 15)))
    }

    @Test
    fun `granting twice adds both amounts and a new day starts from zero`() {
        val first = grantExtra(null, today, null, minutes(15))
        val second = grantExtra(first, today, "video", minutes(30))
        val third = grantExtra(second, today, "video", minutes(15))

        assertEquals(ExtraTime(today, minutes(15), mapOf("video" to minutes(45))), third)
        assertEquals(
            ExtraTime(today.plusDays(1), minutes(15)),
            grantExtra(third, today.plusDays(1), null, minutes(15)),
        )
    }
}
