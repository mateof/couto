package io.github.mateof.couto.ui.parent

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.data.Notice
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.data.Opening
import io.github.mateof.couto.engine.LiftedReason
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.ui.PageFrame
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.durationText

@Composable
fun NoticesScreen(notices: List<Notice>, onBack: () -> Unit) {
    PageFrame(stringResource(R.string.notices), onBack) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (notices.isEmpty()) item { SupportText(stringResource(R.string.no_notices)) }
            items(notices.asReversed(), key = { it.id }) { notice ->
                Column(Modifier.padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
                    Text(noticeText(notice), style = MaterialTheme.typography.bodyLarge)
                    SupportText(
                        DateUtils.formatDateTime(
                            LocalContext.current,
                            notice.createdAt.toEpochMilli(),
                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun noticeText(notice: Notice): String {
    val app = notice.app?.let { appLabel(it) }.orEmpty()
    return when (notice.type) {
        NoticeType.PIN_FAILURES -> stringResource(R.string.notice_pin_failures)
        NoticeType.NEW_APP -> stringResource(R.string.notice_new_app, app)
        NoticeType.APP_NOT_BLOCKED -> stringResource(R.string.notice_app_not_blocked, app)
        NoticeType.RULE_IGNORED -> stringResource(R.string.notice_rule_ignored, app)
        NoticeType.OPENED_WITH_PIN -> notice.opening?.let { openingText(R.string.notice_opened_with_pin, it) }.orEmpty()
        NoticeType.OPENED_WITH_CODE -> notice.opening?.let { openingText(R.string.notice_opened_with_code, it) }.orEmpty()
        NoticeType.USAGE_ACCESS_LOST -> stringResource(R.string.notice_usage_access_lost)
        NoticeType.CLOCK_CHANGED -> stringResource(R.string.notice_clock_changed)
        NoticeType.REPEATED_FAILURES -> stringResource(R.string.notice_repeated_failures)
        NoticeType.RECOVERY_USED -> stringResource(R.string.notice_recovery_used)
        NoticeType.STORAGE_FULL -> stringResource(R.string.storage_full_title)
        NoticeType.DATA_RECOVERED -> stringResource(R.string.notice_data_recovered)
        NoticeType.DATA_LOST -> stringResource(R.string.notice_data_lost)
        NoticeType.RULES_LOST -> stringResource(R.string.rules_lost_title)
        NoticeType.ROLE_NOT_CHANGED -> stringResource(R.string.notice_role_not_changed, app)
        NoticeType.STEP_FAILED -> stringResource(R.string.notice_step_failed)
        NoticeType.RELEASE_INTERRUPTED -> stringResource(R.string.notice_release_interrupted)
        NoticeType.NEWER_DATA -> stringResource(R.string.newer_data_title)
    }
}

@Composable
private fun openingText(@StringRes text: Int, opening: Opening): String {
    val length = when (val choice = opening.choice) {
        is UnlockChoice.For -> stringResource(R.string.unlock_for, durationText(choice.duration))
        UnlockChoice.UntilNextSchedule -> stringResource(R.string.unlock_until_next)
        UnlockChoice.UntilLockedAgain -> stringResource(R.string.unlock_until_locked_again)
        UnlockChoice.PauseRules -> stringResource(R.string.paused_rules)
    }
    val reason = when (opening.reason) {
        LiftedReason.ORDER -> R.string.lifted_order
        LiftedReason.LOST_MODE -> R.string.lifted_lost_mode
        LiftedReason.DOWNTIME -> R.string.lifted_downtime
        LiftedReason.SCHOOL -> R.string.lifted_school
        LiftedReason.USAGE_ACCESS -> R.string.lifted_usage_access
        LiftedReason.TOTAL_LIMIT -> R.string.lifted_total_limit
        LiftedReason.APP_LIMIT -> R.string.lifted_app_limit
        null -> R.string.lifted_nothing
    }
    return stringResource(text, stringResource(reason), length)
}
