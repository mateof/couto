package io.github.mateof.couto.data

import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet

data class LocalState(
    val isSetUp: Boolean = false,
    val rules: RuleSet = RuleSet(),
    val lock: LockOrder? = null,
    val unlock: AdminUnlock = AdminUnlock(),
    val extra: ExtraTime? = null,
    val inventory: AppInventory = AppInventory(),
    val areRulesLost: Boolean = false,
) {
    fun inventoryOver(installed: Set<String>): AppInventory =
        if (areRulesLost && inventory == AppInventory()) AppInventory(known = installed) else inventory
}
