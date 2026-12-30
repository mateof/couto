package io.github.mateof.couto.ui.child

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.RequestStatus
import io.github.mateof.couto.data.TimeRequest
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.ChoiceRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.minutesText
import java.time.ZonedDateTime

private val amounts = listOf(15, 30, 60)

sealed interface RequestTarget {
    data object Everything : RequestTarget
    data class App(val name: String) : RequestTarget
}

fun requestTargets(snapshot: DeviceSnapshot): List<RequestTarget> {
    val everything = RequestTarget.Everything.takeIf { snapshot.decision.totalRemaining != null }
    val apps = snapshot.decision.blockedApps.filterValues { it == BlockReason.APP_LIMIT }.keys.sorted()
    return listOfNotNull(everything) + apps.map(RequestTarget::App)
}

fun requestTarget(app: String, reason: BlockReason?): List<RequestTarget> = when (reason) {
    BlockReason.APP_LIMIT -> listOf(RequestTarget.App(app))
    BlockReason.TOTAL_LIMIT -> listOf(RequestTarget.Everything)
    else -> emptyList()
}

@Composable
fun TimeRequests(targets: List<RequestTarget>, now: ZonedDateTime?) {
    val app = LocalContext.current.couto
    val link by app.trebello.link.collectAsState()
    val state by app.store.state.collectAsState()
    val status by app.trebello.status.collectAsState()
    var isAsking by remember { mutableStateOf(false) }
    if (now == null || targets.isEmpty() || link?.isRevoked != false) return

    val latest = targets.mapNotNull { target -> state.requests.lastOrNull { it.target == target && isRecent(it, now) } }
    val available = targets - latest.filter { it.status == RequestStatus.PENDING }.map { it.target }.toSet()
    if (latest.isNotEmpty()) {
        InfoCard { latest.forEach { SupportText(requestText(it, isOffline = status.problem != null)) } }
    }
    if (available.isNotEmpty()) SecondaryButton(stringResource(R.string.ask_time)) { isAsking = true }
    if (isAsking && available.isNotEmpty()) {
        AskDialog(available, onDismiss = { isAsking = false }) { target, minutes ->
            isAsking = false
            app.trebello.askForTime((target as? RequestTarget.App)?.name, minutes)
        }
    }
}

@Composable
private fun AskDialog(targets: List<RequestTarget>, onDismiss: () -> Unit, onAsk: (RequestTarget, Int) -> Unit) {
    var target by remember { mutableStateOf(targets.first()) }
    var minutes by remember { mutableIntStateOf(amounts.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ask_time)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                amounts.forEach { ChoiceRow(minutesText(it), minutes == it) { minutes = it } }
                SectionTitle(stringResource(R.string.extra_for))
                targets.forEach { ChoiceRow(targetName(it), target == it) { target = it } }
            }
        },
        confirmButton = { TextButton(onClick = { onAsk(target, minutes) }) { Text(stringResource(R.string.ask_send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private val TimeRequest.target: RequestTarget
    get() = app?.let(RequestTarget::App) ?: RequestTarget.Everything

private fun isRecent(request: TimeRequest, now: ZonedDateTime): Boolean =
    request.status == RequestStatus.PENDING || (request.answeredAt ?: request.askedAt).atZone(now.zone).toLocalDate() == now.toLocalDate()

@Composable
private fun targetName(target: RequestTarget): String = when (target) {
    is RequestTarget.App -> appLabel(target.name)
    RequestTarget.Everything -> stringResource(R.string.extra_all)
}

@Composable
private fun requestText(request: TimeRequest, isOffline: Boolean): String {
    val answer = when (request.status) {
        RequestStatus.PENDING -> stringResource(if (isOffline) R.string.request_offline else R.string.request_pending)
        RequestStatus.APPROVED -> stringResource(R.string.request_approved, minutesText(request.grantedMinutes ?: request.minutes))
        RequestStatus.REJECTED -> stringResource(R.string.request_rejected)
        RequestStatus.NOT_ACCEPTED -> stringResource(R.string.request_not_accepted)
    }
    return stringResource(R.string.request_line, targetName(request.target), minutesText(request.minutes), answer)
}
