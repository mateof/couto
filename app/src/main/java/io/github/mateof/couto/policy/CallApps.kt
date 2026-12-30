package io.github.mateof.couto.policy

class CallApps(private val dialer: RoleHolders, val emergency: Set<String>) {
    val essential: Set<String>
        get() = dialer.system + emergency

    val allowedWhileLocked: Set<String>
        get() = essential + setOfNotNull(dialer.active)

    val dialers: Set<String>
        get() = dialer.system + dialer.others
}
