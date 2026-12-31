package io.github.mateof.couto

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class FullStart(
    private val scope: CoroutineScope,
    private val main: CoroutineDispatcher,
    private val isUnlocked: () -> Boolean,
    private val installGuard: () -> Unit,
    private val isFailing: () -> Boolean,
    private val rescue: suspend () -> Unit,
    private val startServices: () -> Unit,
) {
    private val hasStarted = AtomicBoolean()

    fun startWithProcess() {
        if (!begin()) return
        if (isFailing()) runBlocking { rescue() }
        startServices()
    }

    fun startAfterUnlock() {
        if (hasStarted.get() || !isUnlocked() || !begin()) return
        if (isFailing()) rescueThenStart() else startServices()
    }

    private fun begin(): Boolean {
        if (!hasStarted.compareAndSet(false, true)) return false
        installGuard()
        return true
    }

    private fun rescueThenStart() {
        scope.launch {
            try {
                rescue()
            } finally {
                withContext(NonCancellable + main) { startServices() }
            }
        }
    }
}
