package io.github.mateof.couto.trebello

import java.time.Duration
import org.json.JSONObject

class Reports(private val outbox: Outbox, private val phone: PhoneSide, private val elapsedMillis: () -> Long) {
    private var noticedStanding: String? = null
    private var reportedStanding: String? = null
    private var reportedInventory: String? = null
    private var routineDueAtMillis = 0L

    @Synchronized
    fun hasNews(): Boolean {
        val standing = phone.report()?.standing
        if (standing == null || standing == noticedStanding) return false
        noticedStanding = standing
        return true
    }

    @Synchronized
    fun collect() {
        val report = phone.report() ?: return
        val isRoutineDue = elapsedMillis() >= routineDueAtMillis
        if (isRoutineDue || report.standing != reportedStanding) {
            outbox.put(STATUS, LATEST, report.status(phone.now()))
            reportedStanding = report.standing
        }
        if (isRoutineDue) {
            outbox.put(USAGE, report.usage.day.toString(), usageData(report.usage))
            routineDueAtMillis = elapsedMillis() + (if (phone.isInteractive) whileAwake else whileAsleep).toMillis()
        }
        val apps = inventoryData(phone.installedApps())
        if (apps.toString() == reportedInventory) return
        outbox.put(INVENTORY, LATEST, JSONObject().put("apps", apps).put("actualizadoEn", phone.now().toEpochMilli()))
        reportedInventory = apps.toString()
    }

    @Synchronized
    fun renew() {
        reportedStanding = null
        routineDueAtMillis = 0
        collect()
    }

    @Synchronized
    fun startAgain() {
        noticedStanding = null
        reportedStanding = null
        reportedInventory = null
        routineDueAtMillis = 0
    }

    private companion object {
        val whileAwake: Duration = Duration.ofMinutes(5)
        val whileAsleep: Duration = Duration.ofMinutes(15)
    }
}
