package io.github.mateof.couto.data

import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.UnlockChoice
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class NoticeLogTest {
    private val test = TestStorage()

    private fun log() = NoticeLog(test.open()) { Instant.parse("2026-03-10T17:00:00Z") }

    @Test
    fun `installing the same app again and again does not push out other notices`() {
        val log = log()
        log.add(NoticeType.PIN_FAILURES)
        repeat(500) { log.add(NoticeType.NEW_APP, "game") }

        assertEquals(listOf(NoticeType.PIN_FAILURES, NoticeType.NEW_APP), log.notices.value.map { it.type })
    }

    @Test
    fun `repeating a kind of notice does not push out failed PINs openings nor the full disk`() {
        val log = log()
        log.add(NoticeType.PIN_FAILURES)
        log.addOpening(Opening(LiftedReason.ORDER, UnlockChoice.UntilLockedAgain), isWithCode = false)
        log.add(NoticeType.STORAGE_FULL)
        repeat(200) { log.add(NoticeType.USAGE_ACCESS_LOST) }

        val counts = log().notices.value.groupingBy { it.type }.eachCount()

        assertEquals(
            mapOf(
                NoticeType.PIN_FAILURES to 1,
                NoticeType.OPENED_WITH_PIN to 1,
                NoticeType.STORAGE_FULL to 1,
                NoticeType.USAGE_ACCESS_LOST to 20,
            ),
            counts,
        )
    }

    @Test
    fun `the log with every quota full fits in its file`() {
        val log = log()
        NoticeType.entries.forEach { type -> repeat(type.quota) { log.add(type, "org.example.a.rather.long.package.name.number$it") } }

        assertEquals(NoticeType.entries.sumOf { it.quota }, log().notices.value.size)
    }

    @Test
    fun `with a full disk new notices are still saved`() {
        val log = log()
        log.add(NoticeType.NEW_APP, "game")
        test.disk.isFull = true
        log.add(NoticeType.PIN_FAILURES)

        assertEquals(listOf(NoticeType.NEW_APP, NoticeType.PIN_FAILURES), log().notices.value.map { it.type })
    }

    @Test
    fun `every reason and length of an opening survives being saved`() {
        val choices = listOf(
            UnlockChoice.For(Duration.ofMinutes(15)),
            UnlockChoice.UntilNextSchedule,
            UnlockChoice.UntilLockedAgain,
            UnlockChoice.PauseRules,
        )
        val log = log()
        LiftedReason.entries.plus(null).forEach { reason -> choices.forEach { listOf(false, true).forEach { isWithCode -> log.addOpening(Opening(reason, it), isWithCode) } } }

        assertEquals(log.notices.value, log().notices.value)
    }

    @Test
    fun `a damaged log starts empty and keeps working`() {
        test.damage("notices.json", test.main, content = "{\"notices\":[{\"id\":\"1\",\"type\":\"other\",\"createdAt\":1}]}")
        val log = log()

        assertEquals(emptyList<Notice>(), log.notices.value)
        log.add(NoticeType.DATA_LOST)
        assertEquals(1, log().notices.value.size)
    }
}
