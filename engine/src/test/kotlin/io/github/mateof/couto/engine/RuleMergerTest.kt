package io.github.mateof.couto.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class RuleMergerTest {
    @Test
    fun `a device rule replaces the child rule for the same app and keeps the rest`() {
        val child = RuleSet(
            apps = mapOf("game" to AppAccess.BLOCKED, "chat" to AppAccess.BLOCKED),
            appLimits = mapOf("video" to everyDay(30), "music" to everyDay(60)),
        )
        val device = RuleSet(
            apps = mapOf("game" to AppAccess.ALLOWED),
            appLimits = mapOf("video" to everyDay(90)),
        )

        val merged = mergeRules(child, device)

        assertEquals(mapOf("game" to AppAccess.ALLOWED, "chat" to AppAccess.BLOCKED), merged.apps)
        assertEquals(mapOf("video" to everyDay(90), "music" to everyDay(60)), merged.appLimits)
    }

    @Test
    fun `the total limit of the device wins and the one of the child is used when missing`() {
        val child = RuleSet(totalLimit = everyDay(120))

        assertEquals(everyDay(60), mergeRules(child, RuleSet(totalLimit = everyDay(60))).totalLimit)
        assertEquals(everyDay(120), mergeRules(child, RuleSet()).totalLimit)
    }

    @Test
    fun `schedules of child and device are added`() {
        val school = night().copy(id = "school", kind = ScheduleKind.SCHOOL)

        val merged = mergeRules(RuleSet(schedules = listOf(night())), RuleSet(schedules = listOf(school)))

        assertEquals(listOf("night", "school"), merged.schedules.map { it.id })
    }

    @Test
    fun `new apps are blocked unless someone chose otherwise`() {
        assertEquals(NewApps.BLOCK, mergeRules(RuleSet(), RuleSet()).newAppsOrDefault)
        assertEquals(NewApps.ALLOW, mergeRules(RuleSet(newApps = NewApps.ALLOW), RuleSet()).newAppsOrDefault)
        assertEquals(
            NewApps.BLOCK,
            mergeRules(RuleSet(newApps = NewApps.ALLOW), RuleSet(newApps = NewApps.BLOCK)).newAppsOrDefault,
        )
    }
}
