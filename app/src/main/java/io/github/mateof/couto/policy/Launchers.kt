package io.github.mateof.couto.policy

import io.github.mateof.couto.engine.VisibleActivity

data class HomeActivity(val activity: VisibleActivity, val priority: Int = 0)

class Launchers(
    private val active: HomeActivity?,
    private val system: List<HomeActivity>,
    installed: List<HomeActivity>,
) {
    private val usable = installed.filter { it.priority >= 0 }

    fun holders(): RoleHolders {
        val systemApps = system.map { it.activity.app }.toSet()
        return RoleHolders(
            active = active?.activity?.app,
            system = systemApps,
            others = usable.map { it.activity.app }.toSet() - systemApps,
        )
    }

    fun homes(): Set<VisibleActivity> =
        (if (active in usable) listOfNotNull(active) else system).map { it.activity }.toSet()
}
