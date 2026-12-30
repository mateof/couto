package io.github.mateof.couto.ui.child

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.engine.ScreenLockReason
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.AppRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.timeText
import java.time.Duration

@Composable
fun LockScreen(
    reason: ScreenLockReason?,
    allowedApps: Set<String>,
    isInCall: Boolean,
    onOpenApp: (String) -> Unit,
    onReturnToCall: () -> Unit,
    onEmergencyCall: () -> Unit,
    onUnlock: () -> Unit,
) {
    Notice(
        icon = lockIcon(reason),
        title = lockTitle(reason),
        text = lockText(reason, hasAllowedApps = allowedApps.isNotEmpty()),
        actions = {
            if (isInCall) SecondaryButton(stringResource(R.string.return_to_call), onClick = onReturnToCall)
            PrimaryButton(stringResource(R.string.lock_emergency), onClick = onEmergencyCall)
            TextButton(onClick = onUnlock, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.unlock_as_admin), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
        },
    ) {
        if (reason is ScreenLockReason.BySchedule) SupportText(scheduleLine(reason), textAlign = TextAlign.Center)
        if (allowedApps.isNotEmpty()) {
            SectionTitle(stringResource(R.string.allowed_apps))
            InfoCard {
                allowedApps.sorted().forEach { app -> AppRow(app, stringResource(R.string.open)) { onOpenApp(app) } }
            }
        }
    }
}

@Composable
fun LimitScreen(app: String, reason: BlockReason?, rules: RuleSet, snapshot: DeviceSnapshot?, onClose: () -> Unit, onUnlock: () -> Unit) {
    val today = snapshot?.now?.toLocalDate()
    val isAppLimit = reason == BlockReason.APP_LIMIT
    val limit = if (isAppLimit) rules.appLimits[app] else rules.totalLimit
    Notice(
        icon = R.drawable.ic_clock,
        title = if (isAppLimit) stringResource(R.string.app_limit_title, appLabel(app)) else stringResource(R.string.total_limit_title),
        text = today?.let { tomorrowText(limit?.on(it.plusDays(1))) }.orEmpty(),
        actions = {
            PrimaryButton(stringResource(R.string.back_home), onClick = onClose)
            TextButton(onClick = onUnlock, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.unlock_as_admin), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
        },
    )
}

@Composable
private fun tomorrowText(limit: Duration?): String =
    if (limit == null) stringResource(R.string.tomorrow_no_limit) else stringResource(R.string.tomorrow_limit, durationText(limit))

@Composable
private fun Notice(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    actions: @Composable ColumnScope.() -> Unit,
    details: @Composable ColumnScope.() -> Unit = {},
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().padding(16.dp).semantics { paneTitle = title },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                details()
            }
            Column(
                modifier = Modifier.widthIn(max = 600.dp).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = actions,
            )
        }
    }
}

@DrawableRes
private fun lockIcon(reason: ScreenLockReason?): Int = when {
    reason !is ScreenLockReason.BySchedule -> R.drawable.ic_pause
    reason.window.schedule.kind == ScheduleKind.SCHOOL -> R.drawable.ic_school
    else -> R.drawable.ic_moon
}

@Composable
private fun lockTitle(reason: ScreenLockReason?): String = stringResource(
    when {
        reason !is ScreenLockReason.BySchedule -> R.string.lock_title
        reason.window.schedule.kind == ScheduleKind.SCHOOL -> R.string.school_title
        else -> R.string.downtime_title
    },
)

@Composable
private fun lockText(reason: ScreenLockReason?, hasAllowedApps: Boolean): String = when (reason) {
    is ScreenLockReason.BySchedule -> stringResource(
        if (hasAllowedApps) R.string.schedule_until_with_apps else R.string.schedule_until,
        timeText(reason.window.end),
    )
    is ScreenLockReason.ByOrder ->
        reason.order.until?.let { stringResource(R.string.lock_until, timeText(it)) } ?: stringResource(R.string.lock_text)
    null -> stringResource(R.string.lock_text)
}

@Composable
private fun scheduleLine(reason: ScreenLockReason.BySchedule): String =
    stringResource(R.string.schedule_line, reason.window.schedule.name, scheduleText(reason.window.schedule))
