package io.github.mateof.couto

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class FullStart(
    private val scope: CoroutineScope,
    private val isUnlocked: () -> Boolean,
    private val installGuard: () -> Unit,
    private val isFailing: () -> Boolean,
    private val rescue: suspend () -> Unit,
    private val endLockedBoot: () -> Unit,
    private val wasReleaseCutOff: () -> Boolean,
    private val startServices: () -> Unit,
    private val canManage: () -> Boolean,
    private val launchMonitor: () -> Unit,
) {
    private val hasStarted = AtomicBoolean()
    private val ready = MutableStateFlow(false)

    val isReady: StateFlow<Boolean> = ready.asStateFlow()

    fun startWithProcess() {
        if (!begin()) return
        if (isFailing()) runBlocking { rescue() }
        val mustBringMonitorBack = wasReleaseCutOff()
        startServices()
        ready.value = true
        if (mustBringMonitorBack) startMonitor()
    }

    fun startAfterUnlock() {
        if (hasStarted.get() || !isUnlocked() || !begin()) return
        scope.launch {
            try {
                if (isFailing()) rescue()
            } finally {
                startTheRest()
            }
        }
    }

    fun startMonitor() {
        if (ready.value && canManage()) launchMonitor()
    }

    private fun begin(): Boolean {
        if (!hasStarted.compareAndSet(false, true)) return false
        installGuard()
        return true
    }

    private fun startTheRest() {
        endLockedBoot()
        startServices()
        ready.value = true
        startMonitor()
    }
}
