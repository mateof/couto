package io.github.mateof.couto.ui.link

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.trebello.Link
import io.github.mateof.couto.trebello.SyncProblem
import io.github.mateof.couto.trebello.SyncStatus
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.timeText
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Composable
fun ConnectionScreen(link: Link?, onBack: () -> Unit, onLink: () -> Unit) {
    val app = LocalContext.current.couto
    val status by app.trebello.status.collectAsState()
    val refusals by app.trebello.refusals.collectAsState()
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    var isStillListed by remember { mutableStateOf(false) }

    Page(stringResource(R.string.connection), onBack) {
        if (link == null) {
            StatusCard(
                icon = R.drawable.ic_info,
                title = stringResource(R.string.connection_none),
                text = stringResource(if (isStillListed) R.string.unlink_still_listed else R.string.connection_none_text),
            )
            PrimaryButton(stringResource(R.string.link_action), onClick = onLink)
            return@Page
        }
        StatusCard(
            icon = if (needsAttention(link, status)) R.drawable.ic_info else R.drawable.ic_check,
            title = connectionTitle(link, status),
            text = connectionText(link, status),
        )
        SupportText(stringResource(R.string.connection_server, link.appName, link.server.host))
        if (!link.server.isEncrypted) SupportText(stringResource(R.string.link_http_text))
        if (status.misunderstood.isNotEmpty()) {
            val count = status.misunderstood.size
            SupportText(pluralStringResource(R.plurals.connection_misunderstood, count, count))
        }
        if (refusals.isNotEmpty()) SupportText(pluralStringResource(R.plurals.connection_refusals, refusals.size, refusals.size))
        SecondaryButton(stringResource(R.string.link_again), onClick = onLink)
        SecondaryButton(stringResource(R.string.unlink), isDangerous = true) { isAsking = true }
    }
    if (isAsking) {
        AlertDialog(
            onDismissRequest = { isAsking = false },
            title = { Text(stringResource(R.string.unlink_title)) },
            text = { Text(stringResource(R.string.unlink_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        isAsking = false
                        scope.launch { isStillListed = !app.scope.async { app.trebello.unlink() }.await() }
                    },
                ) { Text(stringResource(R.string.unlink)) }
            },
            dismissButton = {
                TextButton(onClick = { isAsking = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

fun needsAttention(link: Link, status: SyncStatus): Boolean = link.isRevoked || status.problem == SyncProblem.TOKEN_LOST

@Composable
fun connectionTitle(link: Link, status: SyncStatus): String = stringResource(
    when {
        link.isRevoked -> R.string.connection_revoked
        status.problem == SyncProblem.TOKEN_LOST -> R.string.connection_token_lost
        status.problem != null -> R.string.connection_failing
        else -> R.string.connection_linked
    },
)

@Composable
fun connectionText(link: Link, status: SyncStatus): String {
    if (needsAttention(link, status)) return stringResource(R.string.connection_relink_text)
    val problem = when (status.problem) {
        SyncProblem.NO_CONNECTION -> stringResource(R.string.link_no_connection)
        SyncProblem.REFUSED, SyncProblem.UNEXPECTED_ANSWER -> stringResource(R.string.connection_refused)
        SyncProblem.TOKEN_LOST, null -> null
    }
    val lastSync = status.lastSync?.let { stringResource(R.string.connection_last_sync, timeText(it)) }
        ?: stringResource(R.string.connection_never_synced)
    return listOfNotNull(problem, lastSync).joinToString(" ")
}
