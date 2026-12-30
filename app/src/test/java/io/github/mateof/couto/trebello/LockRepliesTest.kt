package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.LockReply
import io.github.mateof.couto.data.PanelOrder
import io.github.mateof.couto.data.ReplyState
import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.LockOrder
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LockRepliesTest {
    private val now = PHONE_NOW.toInstant()
    private val order = PanelOrder("one", isActive = true, until = null, askedAt = now)
    private val locked = LocalState(isSetUp = true, panelOrder = order, lock = LockOrder("one"))

    private fun LocalState.reply(error: String? = null, at: Instant = now) = replyToPanel(decisionOf(this), error, at)

    @Test
    fun `without an order there is nothing to answer`() {
        assertNull(LocalState(isSetUp = true, lock = LockOrder("local")).reply())
    }

    @Test
    fun `a lock is applied only when Android accepted it and otherwise says why`() {
        assertEquals(LockReply("one", ReplyState.APPLIED, now), locked.reply())
        assertEquals(LockReply("one", ReplyState.FAILED, now, "rejected"), locked.reply("rejected"))
    }

    @Test
    fun `the moment of the answer does not move while it says the same`() {
        val replied = locked.copy(lockReply = locked.reply())

        assertEquals(replied.lockReply, replied.reply(at = now.plusSeconds(60)))
        assertEquals(LockReply("one", ReplyState.FAILED, now.plusSeconds(60), "rejected"), replied.reply("rejected", now.plusSeconds(60)))
    }

    @Test
    fun `a lock opened here or already ended is told as such`() {
        assertEquals(ReplyState.OPENED, locked.copy(unlock = AdminUnlock(liftedLocks = setOf("one"))).reply()?.state)
        assertEquals(ReplyState.ENDED, locked.copy(panelOrder = order.copy(until = now)).reply()?.state)
    }

    @Test
    fun `an unlock is applied once no lock is in force and stays applied when locked here later`() {
        val unlock = order.copy(id = "two", isActive = false)

        assertEquals(ReplyState.RECEIVED, locked.copy(panelOrder = unlock).reply()?.state)
        val opened = LocalState(isSetUp = true, panelOrder = unlock)
        assertEquals(LockReply("two", ReplyState.APPLIED, now), opened.reply())
        val lockedAgain = opened.copy(lockReply = opened.reply(), lock = LockOrder("local"))
        assertEquals(opened.reply(), lockedAgain.reply("rejected", now.plusSeconds(60)))
    }

    @Test
    fun `a new order does not inherit the answer of the previous one`() {
        val replied = locked.copy(lockReply = LockReply("zero", ReplyState.APPLIED, now.minusSeconds(9)))

        assertEquals(LockReply("one", ReplyState.APPLIED, now), replied.reply())
    }
}
