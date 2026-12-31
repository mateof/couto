package io.github.mateof.couto

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.ui.child.HomeScreen
import io.github.mateof.couto.ui.child.NotReadyScreen
import io.github.mateof.couto.ui.child.RulesScreen
import io.github.mateof.couto.ui.child.VisibilityScreen
import io.github.mateof.couto.ui.child.VisibleData
import io.github.mateof.couto.ui.child.locationNotices
import io.github.mateof.couto.ui.link.LinkFlow
import io.github.mateof.couto.ui.parent.ParentPanel
import io.github.mateof.couto.ui.parent.ReleasedScreen
import io.github.mateof.couto.ui.parent.ReleasingScreen
import io.github.mateof.couto.ui.pin.PinGate
import io.github.mateof.couto.ui.setup.BatteryExemption
import io.github.mateof.couto.ui.setup.SetupFlow
import io.github.mateof.couto.ui.theme.CoutoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ProtectedActivity() {
    private enum class Screen { HOME, RULES, VISIBILITY, PIN, PARENTS, LINK }

    private var isDeviceOwner by mutableStateOf(false)
    private var hasUsageAccess by mutableStateOf(false)
    private var isBatteryUnrestricted by mutableStateOf(false)
    private var installedApps by mutableStateOf(0)
    private var screen by mutableStateOf(Screen.HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                couto.isReady.first { it }
                refresh()
            }
        }
        setContent { CoutoTheme { Content() } }
    }

    private fun refresh() {
        isDeviceOwner = DeviceOwner(this).isActive
        if (isDeviceOwner) couto.releaseReport.forgetDone()
        hasUsageAccess = couto.monitor.hasUsageAccess
        isBatteryUnrestricted = BatteryExemption.isGranted(this)
        installedApps = couto.catalog.countInstalled()
        MonitorService.startIfDeviceOwner(this)
    }

    override fun onStop() {
        super.onStop()
        if (screen in setOf(Screen.PARENTS, Screen.PIN, Screen.LINK)) screen = Screen.HOME
    }

    @Composable
    private fun Content() {
        val isReady by couto.isReady.collectAsState()
        if (!isReady) return
        val state by couto.store.state.collectAsState()
        val snapshot by couto.monitor.snapshot.collectAsState()
        val notices by couto.notices.notices.collectAsState()
        val link by couto.trebello.link.collectAsState()
        val visibleData = VisibleData(
            installedApps = installedApps,
            usedToday = snapshot?.takeIf { it.hasUsageAccess }?.usage?.total,
            notices = notices.size,
            server = link?.server?.host,
        )
        val release by couto.releaseReport.status.collectAsState()
        val result = release
        val current = snapshot
        val goHome = { screen = Screen.HOME }
        if (screen != Screen.HOME) BackHandler(onBack = goHome)

        when {
            result is ReleaseStatus.Done -> ReleasedScreen(result)
            result == ReleaseStatus.Running -> ReleasingScreen()
            !isDeviceOwner -> NotReadyScreen()
            !state.isSetUp -> SetupFlow(hasUsageAccess, isBatteryUnrestricted, visibleData) { screen = Screen.LINK }
            screen == Screen.LINK -> LinkFlow(goHome, goHome, isSkippable = true)
            screen == Screen.RULES -> RulesScreen(state.rules, goHome)
            screen == Screen.VISIBILITY -> VisibilityScreen(visibleData, goHome)
            screen == Screen.PIN -> PinGate(goHome) { screen = Screen.PARENTS }
            screen == Screen.PARENTS -> ParentPanel(state, snapshot, notices, result, goHome)
            current != null -> {
                LifecycleResumeEffect(state.locatedAt) {
                    couto.location.requestSeen()
                    onPauseOrDispose {}
                }
                HomeScreen(
                    snapshot = current,
                    rules = state.rules,
                    unlock = state.unlock,
                    location = locationNotices(current),
                    onResumeRules = ParentControl(this)::resumeRules,
                    onRules = { screen = Screen.RULES },
                    onVisibility = { screen = Screen.VISIBILITY },
                    onParents = { screen = Screen.PIN },
                )
            }
        }
    }
}
