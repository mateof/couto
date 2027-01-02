package io.github.mateof.couto.lock

import android.app.ActivityManager
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.github.mateof.couto.ProtectedActivity
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.engine.ScreenLockReason
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.ui.child.LocationNotices
import io.github.mateof.couto.ui.child.LockScreen
import io.github.mateof.couto.ui.child.LostModeScreen
import io.github.mateof.couto.ui.child.locationNotices
import io.github.mateof.couto.ui.parent.AdminUnlockFlow
import io.github.mateof.couto.ui.parent.LostModeExit
import io.github.mateof.couto.ui.theme.CoutoTheme
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val CALL_CHECK_MILLIS = 1_000L
val quietForPin: Duration = Duration.ofMinutes(1)
val quietForEmergencies: Duration = Duration.ofMinutes(2)

class LockActivity : ProtectedActivity() {
    private val currentCall by lazy { CurrentCall(this) }
    private val familyCall by lazy { FamilyCall(this) }
    private var isUnlocking by mutableStateOf(false)
    private var isInCall by mutableStateOf(false)
    private var canCallFamily by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        enableEdgeToEdge()
        MonitorService.startIfDeviceOwner(this)
        lifecycleScope.launch {
            couto.isReady.first { it }
            couto.store.state.map { it.lostMode?.id }.distinctUntilChanged().collect(::lostModeChanged)
        }
        setContent { CoutoTheme { Content() } }
    }

    override fun onResume() {
        super.onResume()
        if (couto.isReady.value) couto.alarm.endQuiet()
        val screenLock = ScreenLock(this)
        if (screenLock.isActive) return enterLockTask()
        lifecycleScope.launch {
            couto.isReady.first { it }
            withContext(couto.monitor.dispatcher) { screenLock.clearRemains() }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            if (screenLock.isActive) enterLockTask() else finishAndRemoveTask()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && isUnlocking) stopUnlocking()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (current == this) current = null
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (isUnlocking) couto.alarm.quietFor(quietForPin)
    }

    private fun lostModeChanged(id: String?) {
        isUnlocking = false
        setShowWhenLocked(id != null)
        setTurnScreenOn(id != null)
    }

    private fun startUnlocking() {
        isUnlocking = true
        couto.alarm.quietFor(quietForPin)
    }

    private fun stopUnlocking() {
        isUnlocking = false
        couto.alarm.endQuiet()
    }

    private fun callEmergencies() {
        if (couto.isReady.value) couto.alarm.quietFor(quietForEmergencies) else couto.lockedBoot.work.quietFor(quietForEmergencies)
        EmergencyDialer.open(this)
    }

    @Composable
    private fun Content() {
        LaunchedEffect(Unit) {
            while (true) {
                isInCall = currentCall.isActive()
                canCallFamily = familyCall.isPossible()
                delay(CALL_CHECK_MILLIS)
            }
        }
        val onEmergencyCall = ::callEmergencies.takeIf { EmergencyDialer.canOpen(this) }
        val isReady by couto.isReady.collectAsState()
        if (!isReady) {
            BackHandler {}
            return LockScreen(
                reason = null,
                allowedApps = emptySet(),
                location = LocationNotices(isTracked = false, locatedAt = null),
                isInCall = isInCall,
                onOpenApp = {},
                onReturnToCall = currentCall::show,
                onEmergencyCall = onEmergencyCall,
                onUnlock = {},
            )
        }
        val snapshot by couto.monitor.snapshot.collectAsState()
        val location = locationNotices(snapshot)
        BackHandler(onBack = ::stopUnlocking)
        val decision = snapshot?.decision
        val lostMode = (decision?.screenLock as? ScreenLockReason.ByLostMode)?.lostMode
        if (lostMode != null) {
            if (isUnlocking) return LostModeExit(lostMode, onType = ::onUserInteraction, onClose = ::stopUnlocking)
            LostModeScreen(
                lostMode = lostMode,
                isTracked = location.isTracked,
                isInCall = isInCall,
                unlockText = stringResource(R.string.unlock_as_admin),
                onReturnToCall = currentCall::show,
                onCallFamily = familyCall::start.takeIf { canCallFamily },
                onEmergencyCall = onEmergencyCall,
                onUnlock = ::startUnlocking,
            )
            return
        }
        if (isUnlocking && decision != null) {
            AdminUnlockFlow(decision.inForce, onClose = ::stopUnlocking)
            return
        }
        LockScreen(
            reason = decision?.screenLock,
            allowedApps = decision?.lockAllowedApps.orEmpty(),
            location = location,
            isInCall = isInCall,
            onOpenApp = couto.catalog::open,
            onReturnToCall = currentCall::show,
            onEmergencyCall = onEmergencyCall,
            onUnlock = ::startUnlocking,
        )
    }

    private fun enterLockTask() {
        val activityManager = getSystemService(ActivityManager::class.java)
        if (!isLeaving && activityManager.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask()
    }

    private fun leaveLockTask() = try {
        stopLockTask()
    } catch (error: RuntimeException) {
        Log.e("CoutoLock", "The lock screen could not leave the lock", error)
    }

    companion object {
        @Volatile
        private var current: LockActivity? = null

        @Volatile
        private var isLeaving = false

        fun leavingLockTask(action: () -> Unit) {
            isLeaving = true
            try {
                current?.leaveLockTask()
                action()
            } finally {
                isLeaving = false
            }
        }
    }
}
