package io.github.mateof.couto.ui.parent

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.NavigationRow
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.child.limitText
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.pin.NewPinFlow
import io.github.mateof.couto.ui.setup.UsageAccessButton
import io.github.mateof.couto.ui.pausedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface ParentRoute {
    data object Lock : ParentRoute
    data object Unlock : ParentRoute
    data object Extra : ParentRoute
    data object TotalLimit : ParentRoute
    data object Apps : ParentRoute
    data class App(val name: String) : ParentRoute
    data object Schedules : ParentRoute
    data class EditSchedule(val schedule: Schedule?) : ParentRoute
    data object Notices : ParentRoute
    data object ChangePin : ParentRoute
}

@Composable
fun ParentPanel(
    state: LocalState,
    snapshot: DeviceSnapshot?,
    notices: List<Notice>,
    onExit: () -> Unit,
    onReleased: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes = remember { mutableStateListOf<ParentRoute>() }
    val goBack: () -> Unit = { if (routes.isEmpty()) onExit() else routes.removeAt(routes.lastIndex) }
    BackHandler(onBack = goBack)

    when (val route = routes.lastOrNull()) {
        null -> PanelHome(state, snapshot, notices.size, goBack, onOpen = { routes.add(it) }, onReleased)
        ParentRoute.Lock -> LockOptions(goBack, goBack)
        ParentRoute.Unlock -> if (snapshot != null) UnlockOptions(snapshot.decision.inForce, goBack, goBack)
        ParentRoute.Extra -> ExtraTimeScreen(state, snapshot, goBack)
        ParentRoute.TotalLimit -> TotalLimitScreen(state.rules.totalLimit, goBack)
        ParentRoute.Apps -> AppsScreen(state, goBack) { routes.add(ParentRoute.App(it)) }
        is ParentRoute.App -> AppRuleScreen(route.name, state, goBack)
        ParentRoute.Schedules -> SchedulesScreen(state.rules.schedules, goBack) { routes.add(ParentRoute.EditSchedule(it)) }
        is ParentRoute.EditSchedule -> ScheduleEditor(route.schedule, goBack)
        ParentRoute.Notices -> NoticesScreen(notices, goBack)
        ParentRoute.ChangePin -> NewPinFlow(goBack) { pin, code ->
            scope.launch {
                withContext(Dispatchers.Default) { context.couto.pinVault.save(pin, code) }
                goBack()
            }
        }
    }
}

@Composable
private fun PanelHome(
    state: LocalState,
    snapshot: DeviceSnapshot?,
    noticeCount: Int,
    onBack: () -> Unit,
    onOpen: (ParentRoute) -> Unit,
    onReleased: (List<String>) -> Unit,
) {
    val control = ParentControl(LocalContext.current)
    val isPaused = snapshot != null && state.unlock.isPaused(snapshot.now.toInstant())
    Page(stringResource(R.string.for_parents), onBack) {
        if (snapshot?.hasUsageAccess == false) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.no_access_title), stringResource(R.string.no_access_text))
            UsageAccessButton()
        }
        StatusCard(
            icon = R.drawable.ic_check,
            title = when {
                snapshot?.decision?.screenLock != null -> stringResource(R.string.lock_title)
                isPaused -> pausedText(state.unlock)
                else -> stringResource(R.string.status_free)
            },
            text = snapshot?.let { stringResource(R.string.used_today, durationText(it.usage.total)) }.orEmpty(),
        )
        if (snapshot?.decision?.screenLock == null) {
            PrimaryButton(stringResource(R.string.lock_action)) { onOpen(ParentRoute.Lock) }
        } else {
            PrimaryButton(stringResource(R.string.unlock_action)) { onOpen(ParentRoute.Unlock) }
        }
        if (isPaused) {
            SecondaryButton(stringResource(R.string.resume_rules), onClick = control::resumeRules)
        } else if (snapshot != null && snapshot.decision.screenLock == null) {
            SecondaryButton(stringResource(R.string.pause_limits)) { onOpen(ParentRoute.Unlock) }
        }
        InfoCard {
            NavigationRow(stringResource(R.string.extra_time)) { onOpen(ParentRoute.Extra) }
            NavigationRow(stringResource(R.string.total_limit), limitText(state.rules.totalLimit)) { onOpen(ParentRoute.TotalLimit) }
            NavigationRow(stringResource(R.string.apps), unreviewedText(state)) { onOpen(ParentRoute.Apps) }
            NavigationRow(stringResource(R.string.schedules), schedulesText(state)) { onOpen(ParentRoute.Schedules) }
            NavigationRow(
                stringResource(R.string.notices),
                pluralStringResource(R.plurals.visible_notices, noticeCount, noticeCount),
            ) { onOpen(ParentRoute.Notices) }
            NavigationRow(stringResource(R.string.change_pin)) { onOpen(ParentRoute.ChangePin) }
        }
        ReleaseButton(onReleased)
    }
}

@Composable
private fun unreviewedText(state: LocalState): String? {
    val count = state.inventory.unreviewed.count { it !in state.rules.apps }
    return if (count == 0) null else pluralStringResource(R.plurals.unreviewed_apps, count, count)
}

@Composable
private fun schedulesText(state: LocalState): String =
    if (state.rules.schedules.isEmpty()) stringResource(R.string.no_schedules) else state.rules.schedules.joinToString(", ") { it.name }

@Composable
private fun ReleaseButton(onReleased: (List<String>) -> Unit) {
    val control = ParentControl(LocalContext.current)
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    SecondaryButton(stringResource(R.string.release_action), isDangerous = true) { isAsking = true }
    if (!isAsking) return
    AlertDialog(
        onDismissRequest = { isAsking = false },
        title = { Text(stringResource(R.string.release_title)) },
        text = { Text(stringResource(R.string.release_text)) },
        confirmButton = {
            TextButton(
                onClick = {
                    isAsking = false
                    scope.launch { onReleased(control.release()) }
                },
            ) { Text(stringResource(R.string.release_action)) }
        },
        dismissButton = { TextButton(onClick = { isAsking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
