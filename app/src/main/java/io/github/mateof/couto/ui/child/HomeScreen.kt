package io.github.mateof.couto.ui.child

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.BlockReason
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.ScheduleWindow
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.AppRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.NavigationRow
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.pausedText
import io.github.mateof.couto.ui.setup.UsageAccessButton
import io.github.mateof.couto.ui.timeText
import java.time.Duration
import java.time.Instant

private val soon = Duration.ofMinutes(10)
private val locatedRecently = Duration.ofHours(12)

@Composable
fun NotReadyScreen() {
    Page(stringResource(R.string.app_name), onBack = null) {
        StatusCard(R.drawable.ic_info, stringResource(R.string.home_setup_title), stringResource(R.string.home_setup_text))
    }
}

@Composable
fun HomeScreen(
    snapshot: DeviceSnapshot,
    rules: RuleSet,
    unlock: AdminUnlock,
    isTracked: Boolean,
    locatedAt: Instant?,
    onResumeRules: () -> Unit,
    onRules: () -> Unit,
    onVisibility: () -> Unit,
    onParents: () -> Unit,
) {
    val decision = snapshot.decision
    Page(stringResource(R.string.app_name), onBack = null) {
        LocationCard(isTracked, locatedAt?.takeIf { it.isAfter(snapshot.now.toInstant() - locatedRecently) })
        if (!snapshot.hasUsageAccess) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.no_access_title), stringResource(R.string.no_access_text))
            UsageAccessButton()
        }
        if (unlock.isPaused(snapshot.now.toInstant())) {
            StatusCard(R.drawable.ic_info, pausedText(unlock), stringResource(R.string.paused_text))
            if (unlock.areRulesPaused) SecondaryButton(stringResource(R.string.resume_rules), onClick = onResumeRules)
        }
        TotalCard(snapshot, rules)
        decision.nextWindow?.let { NextScheduleCard(snapshot, it) }
        if (decision.blockedApps.isNotEmpty()) {
            SectionTitle(stringResource(R.string.unavailable_now))
            InfoCard {
                decision.blockedApps.entries.sortedBy { it.value }.forEach { (app, reason) ->
                    AppRow(app, blockReasonText(reason))
                }
            }
        }
        TimeRequests(requestTargets(snapshot), snapshot.now)
        InfoCard {
            NavigationRow(stringResource(R.string.my_rules), onClick = onRules)
            NavigationRow(stringResource(R.string.visibility_title), onClick = onVisibility)
            NavigationRow(stringResource(R.string.for_parents), onClick = onParents)
        }
    }
}

@Composable
private fun LocationCard(isTracked: Boolean, locatedAt: Instant?) {
    if (isTracked) StatusCard(R.drawable.ic_location, stringResource(R.string.tracking_title), stringResource(R.string.tracking_text))
    if (locatedAt != null) {
        StatusCard(R.drawable.ic_location, stringResource(R.string.asked_location_title), stringResource(R.string.asked_location_at, timeText(locatedAt)))
    }
}

@Composable
private fun TotalCard(snapshot: DeviceSnapshot, rules: RuleSet) {
    val remaining = snapshot.decision.totalRemaining
    val limit = rules.totalLimit?.on(snapshot.usage.day)
    InfoCard {
        if (remaining == null || limit == null) {
            Text(stringResource(R.string.no_total_limit), style = MaterialTheme.typography.titleMedium)
            SupportText(stringResource(R.string.used_today, durationText(snapshot.usage.total)))
            return@InfoCard
        }
        val available = remaining + snapshot.usage.total
        TimeRing(
            fraction = if (available.isZero) 0f else remaining.toMillis().toFloat() / available.toMillis(),
            text = durationText(remaining),
        )
        Text(
            text = stringResource(R.string.used_of_limit, durationText(snapshot.usage.total), durationText(available)),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (remaining > Duration.ZERO && remaining < soon) {
            SupportText(stringResource(R.string.finish_soon))
        }
    }
}

@Composable
private fun TimeRing(fraction: Float, text: String) {
    val shown by animateFloatAsState(fraction, label = "ring")
    val track = MaterialTheme.colorScheme.primaryContainer
    val color = MaterialTheme.colorScheme.primary
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 180.dp, minHeight = 180.dp)
                .drawBehind {
                    val width = 12.dp.toPx()
                    val side = size.minDimension - width
                    val corner = Offset((size.width - side) / 2, (size.height - side) / 2)
                    val stroke = Stroke(width, cap = StrokeCap.Round)
                    drawArc(track, 0f, 360f, false, corner, Size(side, side), style = stroke)
                    if (shown > 0f) drawArc(color, -90f, 360f * shown, false, corner, Size(side, side), style = stroke)
                }
                .square(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.padding(32.dp).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(text, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                SupportText(stringResource(R.string.left_today))
            }
        }
    }
}

private fun Modifier.square() = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    val side = maxOf(content.width, content.height)
    layout(side, side) { content.place((side - content.width) / 2, (side - content.height) / 2) }
}

@Composable
private fun NextScheduleCard(snapshot: DeviceSnapshot, next: ScheduleWindow) {
    val wait = Duration.between(snapshot.now, next.start)
    if (wait > Duration.ofDays(1)) return
    StatusCard(
        icon = R.drawable.ic_moon,
        title = stringResource(R.string.next_schedule, next.schedule.name),
        text = stringResource(R.string.next_schedule_time, timeText(next.start), durationText(wait)),
    )
}

@Composable
fun blockReasonText(reason: BlockReason): String = stringResource(
    when (reason) {
        BlockReason.BLOCKED -> R.string.reason_blocked
        BlockReason.NOT_REVIEWED -> R.string.reason_not_reviewed
        BlockReason.SCREEN_LOCKED -> R.string.reason_screen_locked
        BlockReason.NO_USAGE_ACCESS -> R.string.reason_no_usage_access
        BlockReason.APP_LIMIT -> R.string.reason_app_limit
        BlockReason.TOTAL_LIMIT -> R.string.reason_total_limit
    },
)
