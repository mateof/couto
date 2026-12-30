package io.github.mateof.couto.policy

import java.util.concurrent.Executor

private const val RETRY_CHANGE_MILLIS = 10 * 60 * 1000L
private const val TIME_TO_CHANGE_MILLIS = 4_000L

data class RoleHolders(
    val active: String?,
    val system: Set<String>,
    val others: Set<String> = emptySet(),
    val canChange: Boolean = true,
) {
    val needed: Set<String>
        get() = setOfNotNull(active) + if (system.isEmpty() && active !in others) others else emptySet()

    fun replacementFor(blocked: Set<String>): String? = if (active in blocked && canChange) system.firstOrNull() else null
}

interface SystemRole {
    fun holders(): RoleHolders

    fun giveTo(app: String)
}

interface LauncherRole {
    fun holders(): RoleHolders

    fun avoid(blocked: Set<String>)

    fun release()
}

interface RoleFallback {
    fun neededApps(): Set<String>

    fun releaseLauncher()

    fun moveAwayFrom(blocked: Set<String>, isScreenLocked: Boolean): Set<String>
}

class RoleKeeper(
    keyboard: SystemRole,
    dialer: SystemRole,
    private val launcher: LauncherRole,
    background: Executor,
    private val elapsedMillis: () -> Long,
    private val onChanged: () -> Unit,
    private val onFailure: (Throwable) -> Unit,
) : RoleFallback {
    private val keyboardChange = RoleChange(keyboard, Executor(Runnable::run))
    private val dialerChange = RoleChange(dialer, background)
    private val lastNeeded = mutableMapOf<Any, Set<String>>()

    override fun neededApps(): Set<String> =
        needed(keyboardChange) { keyboardChange.role.holders() } +
            needed(dialerChange) { dialerChange.role.holders() } +
            needed(launcher, launcher::holders)

    override fun releaseLauncher() = launcher.release()

    override fun moveAwayFrom(blocked: Set<String>, isScreenLocked: Boolean): Set<String> {
        val unchanged = keyboardChange.moveAwayFrom(blocked) + dialerChange.moveAwayFrom(blocked)
        if (isScreenLocked) return unchanged
        return unchanged + try {
            launcher.avoid(blocked)
            emptySet()
        } catch (error: RuntimeException) {
            onFailure(error)
            needed(launcher, launcher::holders) intersect blocked
        }
    }

    private fun needed(key: Any, holders: () -> RoleHolders): Set<String> = try {
        holders().needed.also { lastNeeded[key] = it }
    } catch (error: RuntimeException) {
        onFailure(error)
        lastNeeded[key].orEmpty()
    }

    private inner class RoleChange(val role: SystemRole, private val executor: Executor) {
        @Volatile
        private var isChanging = false

        @Volatile
        private var failedAtMillis: Long? = null

        @Volatile
        private var acceptedAtMillis: Long? = null

        fun moveAwayFrom(blocked: Set<String>): Set<String> {
            val holders = try {
                role.holders()
            } catch (error: RuntimeException) {
                onFailure(error)
                return emptySet()
            }
            val replacement = holders.replacementFor(blocked)
            if (replacement == null) {
                failedAtMillis = null
                acceptedAtMillis = null
                return emptySet()
            }
            val acceptedAt = acceptedAtMillis
            if (acceptedAt != null && elapsedMillis() - acceptedAt >= TIME_TO_CHANGE_MILLIS) {
                acceptedAtMillis = null
                failedAtMillis = elapsedMillis()
                onFailure(IllegalStateException("Android accepted $replacement but kept ${holders.active}"))
            }
            val failedAt = failedAtMillis
            if (!isChanging && acceptedAtMillis == null && (failedAt == null || elapsedMillis() - failedAt >= RETRY_CHANGE_MILLIS)) {
                isChanging = true
                executor.execute { change(replacement) }
            }
            return if (failedAtMillis == null) emptySet() else setOfNotNull(holders.active)
        }

        private fun change(replacement: String) {
            try {
                role.giveTo(replacement)
                if (role.holders().active != replacement) acceptedAtMillis = elapsedMillis()
            } catch (error: RuntimeException) {
                failedAtMillis = elapsedMillis()
                onFailure(error)
            } finally {
                isChanging = false
            }
            onChanged()
        }
    }
}
