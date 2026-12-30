package io.github.mateof.couto.engine

data class AppInventory(
    val known: Set<String> = emptySet(),
    val unreviewed: Set<String> = emptySet(),
) {
    fun review(installed: Set<String>, policy: NewApps): InventoryReview {
        val newApps = installed - known - unreviewed
        val inventory = when (policy) {
            NewApps.BLOCK -> AppInventory(known, (unreviewed + newApps) intersect installed)
            NewApps.ALLOW -> AppInventory(known + unreviewed + newApps)
        }
        return InventoryReview(inventory, newApps)
    }
}

data class InventoryReview(val inventory: AppInventory, val newApps: Set<String>)
