package io.github.mateof.couto.ui.parent

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.data.ReleaseStatus
import io.github.mateof.couto.ui.AppRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.appLabel

@Composable
fun ReleaseButton() {
    val control = ParentControl(LocalContext.current)
    var isAsking by remember { mutableStateOf(false) }
    SecondaryButton(stringResource(R.string.release_action), isDangerous = true) { isAsking = true }
    if (isAsking) {
        ReleaseDialog(
            title = stringResource(R.string.release_title),
            text = stringResource(R.string.release_text),
            action = stringResource(R.string.release_action),
            onDismiss = { isAsking = false },
        ) { control.release() }
    }
}

@Composable
fun StillPausedScreen(apps: Set<String>) {
    val control = ParentControl(LocalContext.current)
    var isAsking by remember { mutableStateOf(false) }
    BackHandler(onBack = control::cancelRelease)
    Page(stringResource(R.string.release_stopped_title), control::cancelRelease) {
        SupportText(stringResource(R.string.release_stopped_text))
        InfoCard { apps.sorted().forEach { AppRow(it, stringResource(R.string.still_paused)) } }
        PrimaryButton(stringResource(R.string.retry)) { control.release() }
        SecondaryButton(stringResource(R.string.release_anyway), isDangerous = true) { isAsking = true }
    }
    if (isAsking) {
        ReleaseDialog(
            title = stringResource(R.string.release_anyway_title),
            text = stringResource(R.string.release_anyway_text, appNames(apps)),
            action = stringResource(R.string.release_anyway),
            onDismiss = { isAsking = false },
        ) { control.release(leavePausedApps = true) }
    }
}

@Composable
fun ReleasingScreen() {
    BackHandler {}
    Page(stringResource(R.string.app_name), onBack = null) {
        StatusCard(R.drawable.ic_clock, stringResource(R.string.releasing_title), stringResource(R.string.releasing_text))
    }
}

@Composable
fun ReleasedScreen(result: ReleaseStatus.Done) {
    val isComplete = result.pausedApps.isEmpty() && result.failedSteps.isEmpty()
    Page(stringResource(R.string.app_name), onBack = null) {
        StatusCard(
            icon = if (isComplete) R.drawable.ic_check else R.drawable.ic_info,
            title = stringResource(if (isComplete) R.string.released_title else R.string.released_partly_title),
            text = stringResource(R.string.released_text),
        )
        if (result.pausedApps.isNotEmpty()) SupportText(stringResource(R.string.released_paused_apps, appNames(result.pausedApps)))
        if (result.pausedByOthers.isNotEmpty()) {
            SupportText(stringResource(R.string.released_paused_by_others, appNames(result.pausedByOthers)))
        }
        if (result.failedSteps.isNotEmpty()) {
            SupportText(stringResource(R.string.released_partly_text, result.failedSteps.joinToString(", ")))
        }
    }
}

@Composable
private fun appNames(apps: Set<String>): String = apps.sorted().map { appLabel(it) }.joinToString(", ")

@Composable
private fun ReleaseDialog(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
