package io.github.mateof.couto.ui.parent

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.update.CheckResult
import io.github.mateof.couto.update.UpdateActivity
import io.github.mateof.couto.update.UpdateProblem
import io.github.mateof.couto.update.UpdateStatus
import io.github.mateof.couto.update.Updater
import io.github.mateof.couto.update.WaitReason
import kotlinx.coroutines.launch

@Composable
fun UpdatesScreen(updater: Updater, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.couto
    val status by updater.status.collectAsState()
    val installed = remember { app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty() }
    val activity = status.activityInCourse

    Page(stringResource(R.string.updates), onBack) {
        StatusCard(
            icon = if (needsAttention(status)) R.drawable.ic_info else R.drawable.ic_check,
            title = updateTitle(status),
            text = updateText(status),
        )
        if (activity is UpdateActivity.Downloading && activity.percent != null) {
            LinearProgressIndicator(progress = { activity.percent / 100f }, modifier = Modifier.fillMaxWidth())
        } else if (activity != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        SupportText(stringResource(R.string.update_installed, installed))
        status.record.lastCheck?.let {
            val moment = DateUtils.formatDateTime(context, it.at.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
            SupportText(stringResource(R.string.update_last_check, moment))
        }
        if (activity == null) {
            if (status.record.release != null) {
                PrimaryButton(stringResource(R.string.update_now)) { app.scope.launch { app.updating { updateNow() } } }
            }
            SecondaryButton(stringResource(R.string.update_check)) { app.scope.launch { app.updating { check() } } }
        }
        SupportText(stringResource(R.string.updates_text))
    }
}

private val UpdateStatus.activityInCourse: UpdateActivity?
    get() = if (record.installing != null) UpdateActivity.Installing else activity

private fun needsAttention(status: UpdateStatus): Boolean =
    status.activityInCourse == null && (status.record.release != null || status.record.lastCheck?.failures != 0)

@Composable
fun updateTitle(status: UpdateStatus): String {
    val version = status.record.release?.version.orEmpty()
    return when (status.activityInCourse) {
        UpdateActivity.Checking -> stringResource(R.string.update_checking)
        is UpdateActivity.Downloading -> stringResource(R.string.update_downloading, version)
        UpdateActivity.Installing -> stringResource(R.string.update_installing, version)
        null -> when {
            status.record.release == null -> stringResource(checkTitle(status.record.lastCheck?.result))
            status.record.failed != null && status.waiting == null -> stringResource(R.string.update_failed, version)
            else -> stringResource(R.string.update_available, version)
        }
    }
}

@StringRes
private fun checkTitle(result: CheckResult?): Int = when (result) {
    null -> R.string.update_not_checked
    CheckResult.AVAILABLE, CheckResult.UP_TO_DATE -> R.string.update_none
    CheckResult.NO_RELEASES -> R.string.update_no_releases
    CheckResult.NO_CONNECTION, CheckResult.UNEXPECTED_ANSWER -> R.string.update_check_failed
}

@Composable
private fun updateText(status: UpdateStatus): String {
    val record = status.record
    val failed = record.failed
    val activity = status.activityInCourse
    return when {
        activity is UpdateActivity.Downloading -> activity.percent?.let { stringResource(R.string.update_percent, it) }.orEmpty()
        activity == UpdateActivity.Installing -> stringResource(R.string.update_installing_text)
        activity == UpdateActivity.Checking -> ""
        record.release == null -> checkText(record.lastCheck?.result)
        status.waiting != null -> stringResource(waitText(status.waiting))
        failed != null -> listOfNotNull(
            stringResource(problemText(failed.problem)),
            failed.androidCode?.let { stringResource(R.string.update_android_code, it) },
        ).joinToString(" ")
        else -> stringResource(R.string.update_available_text)
    }
}

@Composable
private fun checkText(result: CheckResult?): String = when (result) {
    CheckResult.NO_CONNECTION -> stringResource(R.string.link_no_connection)
    CheckResult.UNEXPECTED_ANSWER -> stringResource(R.string.update_unexpected)
    CheckResult.AVAILABLE, CheckResult.UP_TO_DATE, CheckResult.NO_RELEASES, null -> ""
}

@StringRes
private fun waitText(reason: WaitReason): Int = when (reason) {
    WaitReason.UNMETERED_NETWORK -> R.string.update_waiting_network
    WaitReason.CALL -> R.string.update_waiting_call
    WaitReason.SCREEN_ON -> R.string.update_waiting_screen
    WaitReason.LOST_MODE -> R.string.update_waiting_lost
}

@StringRes
private fun problemText(problem: UpdateProblem): Int = when (problem) {
    UpdateProblem.NO_CONNECTION -> R.string.link_no_connection
    UpdateProblem.UNEXPECTED_ANSWER -> R.string.update_unexpected
    UpdateProblem.NO_SPACE -> R.string.update_no_space
    UpdateProblem.TOO_LARGE, UpdateProblem.DAMAGED, UpdateProblem.OTHER_APP, UpdateProblem.WRONG_VERSION -> R.string.update_damaged
    UpdateProblem.OTHER_SIGNER -> R.string.update_other_signer
    UpdateProblem.NOT_DEVICE_OWNER -> R.string.update_not_owner
    UpdateProblem.NEEDS_CONFIRMATION -> R.string.update_needs_confirmation
    UpdateProblem.BLOCKED -> R.string.update_blocked
    UpdateProblem.INCOMPATIBLE -> R.string.update_incompatible
    UpdateProblem.REJECTED, UpdateProblem.NO_ANSWER -> R.string.update_rejected
}
