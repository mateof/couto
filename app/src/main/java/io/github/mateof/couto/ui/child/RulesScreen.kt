package io.github.mateof.couto.ui.child

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.ui.AppRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.minutesText
import io.github.mateof.couto.ui.timeText
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun RulesScreen(rules: RuleSet, onBack: () -> Unit) {
    Page(stringResource(R.string.my_rules), onBack) {
        SectionTitle(stringResource(R.string.total_limit))
        InfoCard { SupportText(limitText(rules.totalLimit)) }

        SectionTitle(stringResource(R.string.schedules))
        InfoCard {
            if (rules.schedules.isEmpty()) SupportText(stringResource(R.string.no_schedules))
            rules.schedules.forEach { schedule ->
                Text(schedule.name, style = MaterialTheme.typography.bodyLarge)
                SupportText(scheduleText(schedule))
            }
        }

        SectionTitle(stringResource(R.string.apps))
        InfoCard {
            val apps = rules.apps.keys + rules.appLimits.keys
            if (apps.isEmpty()) SupportText(stringResource(R.string.no_app_rules))
            apps.forEach { AppRow(it, appRuleText(rules, it)) }
        }
    }
}

@Composable
fun limitText(limit: DailyLimit?): String {
    if (limit == null || (limit.weekdayMinutes == null && limit.weekendMinutes == null)) {
        return stringResource(R.string.no_limit)
    }
    return stringResource(R.string.limit_by_day, dayLimitText(limit.weekdayMinutes), dayLimitText(limit.weekendMinutes))
}

@Composable
private fun dayLimitText(minutes: Int?): String =
    if (minutes == null) stringResource(R.string.no_limit_short) else minutesText(minutes)

@Composable
fun appRuleText(rules: RuleSet, app: String): String = when (rules.apps[app]) {
    AppAccess.BLOCKED -> stringResource(R.string.access_blocked)
    AppAccess.ALWAYS -> stringResource(R.string.access_always)
    else -> limitText(rules.appLimits[app])
}

@Composable
fun scheduleText(schedule: Schedule): String {
    val endsNextDay = schedule.end <= schedule.start
    return stringResource(
        if (endsNextDay) R.string.schedule_text_next_day else R.string.schedule_text,
        daysText(schedule.days),
        timeText(schedule.start),
        timeText(schedule.end),
    )
}

@Composable
private fun daysText(days: Set<DayOfWeek>): String =
    if (days.size == DayOfWeek.entries.size) {
        stringResource(R.string.every_day)
    } else {
        days.sorted().joinToString(", ") { dayName(it) }
    }

fun dayName(day: DayOfWeek): String = day.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault())
