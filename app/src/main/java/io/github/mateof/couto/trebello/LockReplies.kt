package io.github.mateof.couto.trebello

import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.LockReply
import io.github.mateof.couto.data.PanelOrder
import io.github.mateof.couto.data.ReplyState
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.engine.LockOrder
import java.time.Instant

fun LocalState.replyToPanel(decision: Decision, lockError: String?, now: Instant): LockReply? {
    val order = panelOrder ?: return null
    val previous = lockReply?.takeIf { it.orderId == order.id }
    val isUnlockDone = !order.isActive && previous?.state == ReplyState.APPLIED
    if (isUnlockDone) return previous
    val state = replyState(order, decision, lockError, now)
    val error = lockError.takeIf { state == ReplyState.FAILED }
    return previous?.takeIf { it.state == state && it.error == error } ?: LockReply(order.id, state, now, error)
}

private fun LocalState.replyState(order: PanelOrder, decision: Decision, lockError: String?, now: Instant): ReplyState = when {
    order.isActive && order.until?.isAfter(now) == false -> ReplyState.ENDED
    order.isActive && unlock.opens(LockOrder(order.id, order.until), now) -> ReplyState.OPENED
    order.isActive != (decision.inForce.lock != null) -> ReplyState.RECEIVED
    lockError != null -> ReplyState.FAILED
    else -> ReplyState.APPLIED
}
