package io.github.mateof.couto.control

import android.content.Context
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.Opening
import io.github.mateof.couto.engine.AppInventory
import io.github.mateof.couto.engine.InForce
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.engine.grantExtra
import io.github.mateof.couto.policy.BaseRestrictions
import io.github.mateof.couto.policy.DeviceRelease
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ParentControl(private val context: Context) {
    private val app = context.couto

    suspend fun completeSetup(pin: String, recoveryCode: String) = withContext(Dispatchers.Default) {
        app.pinVault.save(pin, recoveryCode)
        app.catalog.refresh()
        BaseRestrictions(context).apply()
        app.store.update {
            it.copy(isSetUp = true, inventory = AppInventory(known = app.catalog.controllable))
        }
        app.monitor.evaluateSoon()
    }

    fun changeRules(change: (RuleSet) -> RuleSet) {
        app.store.update { it.copy(rules = change(it.rules)) }
        app.monitor.evaluateSoon()
    }

    fun lock(until: Instant?) {
        app.store.update {
            it.copy(lock = LockOrder(UUID.randomUUID().toString(), until), unlock = it.unlock.endedByAdmin())
        }
        app.monitor.evaluateSoon()
    }

    fun open(choice: UnlockChoice, inForce: InForce) {
        val now = app.time.now()
        app.store.update { it.copy(unlock = it.unlock.open(choice, inForce, it.rules.schedules, now)) }
        app.notices.addOpening(Opening(inForce.mainReason, choice))
        app.monitor.evaluateSoon()
    }

    fun resumeRules() {
        app.store.update { it.copy(unlock = it.unlock.endedByAdmin()) }
        app.monitor.evaluateSoon()
    }

    fun grantExtraTime(target: String?, amount: Duration) {
        val today = app.time.now().toLocalDate()
        app.store.update { it.copy(extra = grantExtra(it.extra, today, target, amount)) }
        app.monitor.evaluateSoon()
    }

    suspend fun release(): List<String> = withContext(app.monitor.dispatcher) {
        val pending = DeviceRelease(context).run()
        app.monitor.forget()
        app.store.clear()
        app.pinVault.clear()
        app.notices.clear()
        pending
    }
}
