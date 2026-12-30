package io.github.mateof.couto.lock

import android.app.ActivityManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.mateof.couto.ui.LockScreen
import io.github.mateof.couto.ui.theme.CoutoTheme

class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BackHandler {}
            CoutoTheme {
                LockScreen(onEmergencyCall = { EmergencyDialer.open(this) })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ScreenLock(this).isActive) enterLockTask() else finishAndRemoveTask()
    }

    private fun enterLockTask() {
        val activityManager = getSystemService(ActivityManager::class.java)
        if (activityManager.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask()
    }
}
