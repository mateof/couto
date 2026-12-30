package io.github.mateof.couto.engine

enum class ActivityChange { RESUMED, PAUSED, STOPPED, DESTROYED }

data class VisibleActivity(val app: String, val name: String)

data class VisibleApps(
    val resumed: Set<VisibleActivity> = emptySet(),
    val paused: Set<VisibleActivity> = emptySet(),
) {
    val packages: Set<String>
        get() = (resumed + paused).map { it.app }.toSet()

    fun after(app: String, name: String, change: ActivityChange, homes: Set<VisibleActivity>): VisibleApps {
        val activity = VisibleActivity(app, name)
        return when (change) {
            ActivityChange.RESUMED -> {
                val stillResumed = if (activity in homes) emptySet() else resumed
                VisibleApps(stillResumed + activity, paused - activity)
            }
            ActivityChange.PAUSED -> VisibleApps(resumed - activity, paused + activity)
            ActivityChange.STOPPED, ActivityChange.DESTROYED -> copy(paused = paused - activity)
        }
    }
}
