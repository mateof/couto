package io.github.mateof.couto.lockedboot

import android.app.KeyguardManager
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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import io.github.mateof.couto.ProtectedActivity
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.lock.CALL_CHECK_MILLIS
import io.github.mateof.couto.lock.CurrentCall
import io.github.mateof.couto.lock.EmergencyDialer
import io.github.mateof.couto.lock.FamilyCall
import io.github.mateof.couto.lock.quietForEmergencies
import io.github.mateof.couto.lock.quietForPin
import io.github.mateof.couto.ui.child.LostModeScreen
import io.github.mateof.couto.ui.theme.CoutoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val FOCUS_WAIT_MILLIS = 2_000L

class LostBeforeUnlockActivity : ProtectedActivity() {
    private val lockedBoot by lazy { couto.lockedBoot }
    private val currentCall by lazy { CurrentCall(this) }
    private val familyCall by lazy { FamilyCall(this) }
    private var isInCall by mutableStateOf(false)
    private var canCallFamily by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        lifecycleScope.launch {
            lockedBoot.lostMode.first { it == null }
            finishAndRemoveTask()
        }
        lifecycleScope.launch {
            delay(FOCUS_WAIT_MILLIS)
            if (!hasWindowFocus()) askForDevicePin()
        }
        setContent { CoutoTheme { Content() } }
    }

    private fun unlockDevice() {
        lockedBoot.alarm.quietFor(quietForPin)
        askForDevicePin()
    }

    private fun askForDevicePin() {
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissCancelled() = lockedBoot.alarm.endQuiet()

                override fun onDismissError() = lockedBoot.alarm.endQuiet()
            },
        )
    }

    private fun callEmergencies() {
        lockedBoot.alarm.quietFor(quietForEmergencies)
        EmergencyDialer.open(this)
    }

    @Composable
    private fun Content() {
        val lostMode by lockedBoot.lostMode.collectAsState()
        LaunchedEffect(Unit) {
            while (true) {
                isInCall = currentCall.isActive()
                canCallFamily = familyCall.isPossible()
                delay(CALL_CHECK_MILLIS)
            }
        }
        BackHandler {}
        LostModeScreen(
            lostMode = lostMode ?: return,
            isTracked = false,
            isInCall = isInCall,
            unlockText = stringResource(R.string.unlock_device),
            onReturnToCall = currentCall::show,
            onCallFamily = familyCall::start.takeIf { canCallFamily },
            onEmergencyCall = ::callEmergencies.takeIf { EmergencyDialer.canOpen(this) },
            onUnlock = ::unlockDevice,
        )
    }
}
