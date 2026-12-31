package io.github.mateof.couto.ui.parent

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.trebello.Link
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.NavigationRow
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.child.RulesScreen
import io.github.mateof.couto.ui.child.limitText
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.link.ConnectionScreen
import io.github.mateof.couto.ui.link.LinkFlow
import io.github.mateof.couto.ui.link.connectionText
import io.github.mateof.couto.ui.link.connectionTitle
import io.github.mateof.couto.ui.link.needsAttention
import io.github.mateof.couto.ui.pin.NewPinFlow
import io.github.mateof.couto.ui.pin.NotSavedPage
import io.github.mateof.couto.ui.setup.UsageAccessButton
import io.github.mateof.couto.ui.pausedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface ParentRoute {
    data object Connection : ParentRoute
    data object LinkPhone : ParentRoute
    data object PanelRules : ParentRoute
    data object Lock : ParentRoute
    data object Unlock : ParentRoute
    data object Extra : ParentRoute
    data object TotalLimit : ParentRoute
    data object Apps : ParentRoute
    data class App(val name: String) : ParentRoute
    data object Schedules : ParentRoute
    data class EditSchedule(val schedule: Schedule?) : ParentRoute
    data object Notices : ParentRoute
    data object Updates : ParentRoute
    data object ChangePin : ParentRoute
}

@Composable
fun ParentPanel(
    state: LocalState,
    snapshot: DeviceSnapshot?,
    notices: List<Notice>,
    release: ReleaseStatus,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes = remember { mutableStateListOf<ParentRoute>() }
    val link by context.couto.trebello.link.collectAsState()
    var hasFailedToSave by remember { mutableStateOf(false) }
    val goBack: () -> Unit = {
        hasFailedToSave = false
        if (routes.isEmpty()) onExit() else routes.removeAt(routes.lastIndex)
    }
    BackHandler(onBack = goBack)
    if (release is ReleaseStatus.StillPaused) {
        StillPausedScreen(release.apps)
        return
    }

    when (val route = routes.lastOrNull()) {
        null -> PanelHome(state, snapshot, link, notices.size, goBack, onOpen = { routes.add(it) })
        ParentRoute.Connection -> ConnectionScreen(link, goBack) { routes.add(ParentRoute.LinkPhone) }
        ParentRoute.LinkPhone -> LinkFlow(goBack, goBack)
        ParentRoute.PanelRules -> RulesScreen(state.rules, goBack)
        ParentRoute.Lock -> LockOptions(goBack, goBack)
        ParentRoute.Unlock -> if (snapshot != null) UnlockOptions(snapshot.decision.inForce, goBack, goBack)
        ParentRoute.Extra -> ExtraTimeScreen(state, snapshot, goBack)
        ParentRoute.TotalLimit -> TotalLimitScreen(state.rules.totalLimit, goBack)
        ParentRoute.Apps -> AppsScreen(state, goBack) { routes.add(ParentRoute.App(it)) }
        is ParentRoute.App -> AppRuleScreen(route.name, state, goBack)
        ParentRoute.Schedules -> SchedulesScreen(state.rules.schedules, goBack) { routes.add(ParentRoute.EditSchedule(it)) }
        is ParentRoute.EditSchedule -> ScheduleEditor(route.schedule, goBack)
        ParentRoute.Notices -> NoticesScreen(notices, goBack)
        ParentRoute.Updates -> context.couto.updater?.let { UpdatesScreen(it, goBack) }
        ParentRoute.ChangePin -> if (hasFailedToSave) NotSavedPage(goBack) else NewPinFlow(goBack) { pin, code ->
            scope.launch {
                val isSaved = withContext(Dispatchers.Default) { context.couto.pinVault.save(pin, code) }
                if (isSaved) goBack() else hasFailedToSave = true
            }
        }
    }
}

@Composable
private fun PanelHome(
    state: LocalState,
    snapshot: DeviceSnapshot?,
    link: Link?,
    noticeCount: Int,
    onBack: () -> Unit,
    onOpen: (ParentRoute) -> Unit,
) {
    val context = LocalContext.current
    val control = ParentControl(context)
    val hasUnsavedChanges by context.couto.storage.hasUnsavedChanges.collectAsState()
    val hasNewerData by context.couto.storage.hasNewerData.collectAsState()
    val syncStatus by context.couto.trebello.status.collectAsState()
    val updateStatus = context.couto.updater?.run { status.collectAsState().value }
    val isPaused = snapshot != null && state.unlock.isPaused(snapshot.now.toInstant())
    Page(stringResource(R.string.for_parents), onBack) {
        if (hasNewerData) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.newer_data_title), stringResource(R.string.newer_data_text))
        } else if (state.areRulesLost) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.rules_lost_title), stringResource(R.string.rules_lost_text))
            SecondaryButton(stringResource(R.string.understood), onClick = control::acknowledgeLostRules)
        }
        if (hasUnsavedChanges) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.storage_full_title), stringResource(R.string.storage_full_text))
        }
        if (link != null && needsAttention(link, syncStatus)) {
            StatusCard(R.drawable.ic_info, connectionTitle(link, syncStatus), connectionText(link, syncStatus))
        }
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
            text = snapshot?.let { stringResource(R.string.usage_today, durationText(it.usage.total)) }.orEmpty(),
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
            if (link == null) {
                NavigationRow(stringResource(R.string.total_limit), limitText(state.rules.totalLimit)) { onOpen(ParentRoute.TotalLimit) }
                NavigationRow(stringResource(R.string.apps), unreviewedText(state)) { onOpen(ParentRoute.Apps) }
                NavigationRow(stringResource(R.string.schedules), schedulesText(state)) { onOpen(ParentRoute.Schedules) }
            } else {
                NavigationRow(stringResource(R.string.panel_rules), stringResource(R.string.panel_rules_text)) { onOpen(ParentRoute.PanelRules) }
            }
            NavigationRow(
                stringResource(R.string.notices),
                pluralStringResource(R.plurals.visible_notices, noticeCount, noticeCount),
            ) { onOpen(ParentRoute.Notices) }
            NavigationRow(
                stringResource(R.string.connection),
                link?.let { connectionTitle(it, syncStatus) } ?: stringResource(R.string.connection_none),
            ) { onOpen(ParentRoute.Connection) }
            if (updateStatus != null) {
                NavigationRow(stringResource(R.string.updates), updateTitle(updateStatus)) { onOpen(ParentRoute.Updates) }
            }
            NavigationRow(stringResource(R.string.change_pin)) { onOpen(ParentRoute.ChangePin) }
        }
        ReleaseButton()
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
