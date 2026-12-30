package io.github.mateof.couto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.child.HomeScreen
import io.github.mateof.couto.ui.child.NotReadyScreen
import io.github.mateof.couto.ui.child.RulesScreen
import io.github.mateof.couto.ui.child.VisibilityScreen
import io.github.mateof.couto.ui.child.VisibleData
import io.github.mateof.couto.ui.parent.ParentPanel
import io.github.mateof.couto.ui.pin.PinGate
import io.github.mateof.couto.ui.setup.SetupFlow
import io.github.mateof.couto.ui.theme.CoutoTheme

class MainActivity : ComponentActivity() {
    private enum class Screen { HOME, RULES, VISIBILITY, PIN, PARENTS }

    private var isDeviceOwner by mutableStateOf(false)
    private var hasUsageAccess by mutableStateOf(false)
    private var installedApps by mutableStateOf(0)
    private var screen by mutableStateOf(Screen.HOME)
    private var pendingAfterRelease by mutableStateOf<List<String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CoutoTheme { Content() } }
    }

    override fun onResume() {
        super.onResume()
        isDeviceOwner = DeviceOwner(this).isActive
        hasUsageAccess = couto.monitor.hasUsageAccess
        installedApps = couto.catalog.countInstalled()
        MonitorService.startIfDeviceOwner(this)
    }

    override fun onStop() {
        super.onStop()
        if (screen == Screen.PARENTS || screen == Screen.PIN) screen = Screen.HOME
    }

    @Composable
    private fun Content() {
        val state by couto.store.state.collectAsState()
        val snapshot by couto.monitor.snapshot.collectAsState()
        val notices by couto.notices.notices.collectAsState()
        val visibleData = VisibleData(
            installedApps = installedApps,
            usedToday = snapshot?.takeIf { it.hasUsageAccess }?.usage?.total,
            notices = notices.size,
        )
        val current = snapshot
        val goHome = { screen = Screen.HOME }
        if (screen != Screen.HOME) BackHandler(onBack = goHome)

        when {
            pendingAfterRelease != null -> ReleasedScreen(pendingAfterRelease.orEmpty())
            !isDeviceOwner -> NotReadyScreen()
            !state.isSetUp -> SetupFlow(hasUsageAccess, visibleData)
            screen == Screen.RULES -> RulesScreen(state.rules, goHome)
            screen == Screen.VISIBILITY -> VisibilityScreen(visibleData, goHome)
            screen == Screen.PIN -> PinGate(goHome) { screen = Screen.PARENTS }
            screen == Screen.PARENTS -> ParentPanel(state, snapshot, notices, goHome) { pendingAfterRelease = it }
            current != null -> HomeScreen(
                snapshot = current,
                rules = state.rules,
                unlock = state.unlock,
                onResumeRules = ParentControl(this)::resumeRules,
                onRules = { screen = Screen.RULES },
                onVisibility = { screen = Screen.VISIBILITY },
                onParents = { screen = Screen.PIN },
            )
        }
    }

    @Composable
    private fun ReleasedScreen(pending: List<String>) {
        Page(stringResource(R.string.app_name), onBack = null) {
            StatusCard(
                icon = if (pending.isEmpty()) R.drawable.ic_check else R.drawable.ic_info,
                title = stringResource(if (pending.isEmpty()) R.string.released_title else R.string.released_partly_title),
                text = if (pending.isEmpty()) {
                    stringResource(R.string.released_text)
                } else {
                    stringResource(R.string.released_partly_text, pending.joinToString(", "))
                },
            )
        }
    }
}
