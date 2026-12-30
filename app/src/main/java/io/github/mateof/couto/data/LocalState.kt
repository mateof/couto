package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.TimeGrant
import io.github.mateof.couto.engine.with
import java.time.Instant
import java.time.ZonedDateTime

data class PanelOrder(val id: String, val isActive: Boolean, val until: Instant?, val askedAt: Instant?)

data class LocalState(
    val isSetUp: Boolean = false,
    val rules: RuleSet = RuleSet(),
    val lock: LockOrder? = null,
    val lockedHereAt: Instant? = null,
    val panelOrder: PanelOrder? = null,
    val unlock: AdminUnlock = AdminUnlock(),
    val extra: ExtraTime? = null,
    val grants: List<TimeGrant> = emptyList(),
    val inventory: AppInventory = AppInventory(),
    val areRulesLost: Boolean = false,
) {
    fun inventoryOver(installed: Set<String>): AppInventory =
        if (areRulesLost && inventory == AppInventory()) AppInventory(known = installed) else inventory

    fun extraOn(now: ZonedDateTime): ExtraTime? = extra.with(grants, now)
}
