package io.github.mateof.couto.policy

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class OwnerPolicies(
    private val scope: CoroutineScope,
    private val releaseThread: CoroutineDispatcher,
    private val canManage: () -> Boolean,
    private val isSetUp: () -> Boolean,
    private val grantPermissions: () -> Unit,
    private val applyRestrictions: () -> Unit,
) {
    fun applySoon() {
        scope.launch(releaseThread) {
            if (!canManage()) return@launch
            grantPermissions()
            if (isSetUp()) applyRestrictions()
        }
    }
}
