package io.github.mateof.couto.debug

import io.github.mateof.couto.CoutoApp
import io.github.mateof.couto.policy.AppSuspender

class DebugCoutoApp : CoutoApp() {
    @Volatile
    var refusedApp: String? = null

    override fun createSuspender(): AppSuspender = RefusingSuspender(super.createSuspender()) { refusedApp }
}

private class RefusingSuspender(
    private val suspender: AppSuspender,
    private val refusedApp: () -> String?,
) : AppSuspender by suspender {
    override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> {
        val refused = if (isSuspended) emptySet() else apps.filter { it == refusedApp() }.toSet()
        return suspender.setSuspended(apps - refused, isSuspended) + refused
    }
}
