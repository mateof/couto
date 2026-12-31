package io.github.mateof.couto.lock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mateof.couto.ProtectedActivity
import io.github.mateof.couto.couto
import io.github.mateof.couto.ui.child.LimitScreen
import io.github.mateof.couto.ui.child.locationNotices
import io.github.mateof.couto.ui.parent.AdminUnlockFlow
import io.github.mateof.couto.ui.theme.CoutoTheme

class LimitActivity : ProtectedActivity() {
    private var app by mutableStateOf("")
    private var isUnlocking by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = intent.getStringExtra(EXTRA_APP).orEmpty()
        setContent {
            val snapshot by couto.monitor.snapshot.collectAsState()
            val state by couto.store.state.collectAsState()
            val blockedApps = snapshot?.decision?.blockedApps
            LaunchedEffect(blockedApps, app) {
                if (blockedApps != null && app !in blockedApps) finishAndRemoveTask()
            }
            CoutoTheme {
                val inForce = snapshot?.decision?.inForce
                if (isUnlocking && inForce != null) {
                    AdminUnlockFlow(inForce) { isUnlocking = false }
                    return@CoutoTheme
                }
                BackHandler(onBack = ::goHome)
                LimitScreen(
                    app = app,
                    reason = blockedApps?.get(app),
                    rules = state.rules,
                    snapshot = snapshot,
                    location = locationNotices(snapshot),
                    onClose = ::goHome,
                    onEmergencyCall = { EmergencyDialer.open(this) }
                        .takeIf { app in couto.catalog.dialers && EmergencyDialer.canOpen(this) },
                    onUnlock = { isUnlocking = true },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app = intent.getStringExtra(EXTRA_APP).orEmpty()
        shownApp = app
    }

    override fun onStart() {
        super.onStart()
        shownApp = app
    }

    override fun onStop() {
        super.onStop()
        shownApp = null
        if (!isChangingConfigurations) isUnlocking = false
    }

    private fun goHome() {
        startActivity(homeIntent(this, couto.monitor.snapshot.value?.decision?.blockedApps?.keys.orEmpty()))
        finishAndRemoveTask()
    }

    companion object {
        private const val EXTRA_APP = "app"

        @Volatile
        var shownApp: String? = null
            private set

        fun intent(context: Context, app: String): Intent =
            Intent(context, LimitActivity::class.java)
                .putExtra(EXTRA_APP, app)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
