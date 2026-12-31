package io.github.mateof.couto.lock

import android.app.ActivityManager
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mateof.couto.ProtectedActivity
import io.github.mateof.couto.couto
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.ui.child.LockScreen
import io.github.mateof.couto.ui.child.locationNotices
import io.github.mateof.couto.ui.parent.AdminUnlockFlow
import io.github.mateof.couto.ui.theme.CoutoTheme
import kotlinx.coroutines.delay

private const val CALL_CHECK_MILLIS = 1_000L

class LockActivity : ProtectedActivity() {
    private val currentCall by lazy { CurrentCall(this) }
    private var isUnlocking by mutableStateOf(false)
    private var isInCall by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MonitorService.startIfDeviceOwner(this)
        setContent { CoutoTheme { Content() } }
    }

    override fun onResume() {
        super.onResume()
        if (ScreenLock(this).isActive) enterLockTask() else finishAndRemoveTask()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) isUnlocking = false
    }

    @Composable
    private fun Content() {
        val snapshot by couto.monitor.snapshot.collectAsState()
        val location = locationNotices(snapshot)
        LaunchedEffect(Unit) {
            while (true) {
                isInCall = currentCall.isActive()
                delay(CALL_CHECK_MILLIS)
            }
        }
        BackHandler { isUnlocking = false }
        val decision = snapshot?.decision
        if (isUnlocking && decision != null) {
            AdminUnlockFlow(decision.inForce) { isUnlocking = false }
            return
        }
        LockScreen(
            reason = decision?.screenLock,
            allowedApps = decision?.lockAllowedApps.orEmpty(),
            location = location,
            isInCall = isInCall,
            onOpenApp = couto.catalog::open,
            onReturnToCall = currentCall::show,
            onEmergencyCall = { EmergencyDialer.open(this) }.takeIf { EmergencyDialer.canOpen(this) },
            onUnlock = { isUnlocking = true },
        )
    }

    private fun enterLockTask() {
        val activityManager = getSystemService(ActivityManager::class.java)
        if (activityManager.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask()
    }
}
