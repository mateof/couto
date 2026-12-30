package io.github.mateof.couto.ui.parent

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.couto
import io.github.mateof.couto.engine.Schedule
import io.github.mateof.couto.engine.ScheduleKind
import io.github.mateof.couto.ui.ChoiceRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.NavigationRow
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.SwitchRow
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.child.dayName
import io.github.mateof.couto.ui.child.scheduleText
import io.github.mateof.couto.ui.timeText
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private const val MAX_NAME_LENGTH = 40

@Composable
fun SchedulesScreen(schedules: List<Schedule>, onBack: () -> Unit, onEdit: (Schedule?) -> Unit) {
    Page(stringResource(R.string.schedules), onBack) {
        SupportText(stringResource(R.string.schedules_text))
        if (schedules.isNotEmpty()) {
            InfoCard {
                schedules.forEach { NavigationRow(it.name, scheduleText(it)) { onEdit(it) } }
            }
        }
        PrimaryButton(stringResource(R.string.add_schedule)) { onEdit(null) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditor(current: Schedule?, onBack: () -> Unit) {
    val context = LocalContext.current
    val control = ParentControl(context)
    val catalog = context.couto.catalog
    val defaultName = stringResource(R.string.schedule_default_name)
    var draft by remember { mutableStateOf(current ?: newSchedule(defaultName)) }
    val apps = remember { catalog.controllable.sortedBy { catalog.label(it).lowercase() } }

    Page(stringResource(if (current == null) R.string.add_schedule else R.string.edit_schedule), onBack) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { draft = draft.copy(name = it.take(MAX_NAME_LENGTH)) },
            label = { Text(stringResource(R.string.schedule_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        InfoCard {
            ChoiceRow(stringResource(R.string.kind_downtime), draft.kind == ScheduleKind.DOWNTIME) {
                draft = draft.copy(kind = ScheduleKind.DOWNTIME)
            }
            ChoiceRow(stringResource(R.string.kind_school), draft.kind == ScheduleKind.SCHOOL) {
                draft = draft.copy(kind = ScheduleKind.SCHOOL)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day -> DayChip(day, day in draft.days) { draft = draft.withDay(day) } }
        }
        if (draft.days.isEmpty()) SupportText(stringResource(R.string.choose_a_day))
        InfoCard {
            TimeRow(stringResource(R.string.schedule_start), draft.start) { draft = draft.copy(start = it) }
            TimeRow(stringResource(R.string.schedule_end), draft.end) { draft = draft.copy(end = it) }
            if (draft.end <= draft.start) SupportText(stringResource(R.string.ends_next_day))
        }
        SectionTitle(stringResource(R.string.allowed_apps))
        InfoCard {
            apps.forEach { app ->
                SwitchRow(appLabel(app), app in draft.allowedApps) { draft = draft.withApp(app, it) }
            }
        }
        PrimaryButton(stringResource(R.string.save), enabled = draft.days.isNotEmpty() && draft.name.isNotBlank()) {
            control.changeRules { rules -> rules.copy(schedules = rules.schedules.filterNot { it.id == draft.id } + draft) }
            onBack()
        }
        if (current != null) {
            SecondaryButton(stringResource(R.string.delete), isDangerous = true) {
                control.changeRules { rules -> rules.copy(schedules = rules.schedules.filterNot { it.id == current.id }) }
                onBack()
            }
        }
    }
}

private fun newSchedule(name: String) = Schedule(
    id = UUID.randomUUID().toString(),
    name = name,
    kind = ScheduleKind.DOWNTIME,
    days = DayOfWeek.entries.toSet(),
    start = LocalTime.of(22, 0),
    end = LocalTime.of(7, 0),
)

private fun Schedule.withDay(day: DayOfWeek) = copy(days = if (day in days) days - day else days + day)

private fun Schedule.withApp(app: String, isAllowed: Boolean) =
    copy(allowedApps = if (isAllowed) allowedApps + app else allowedApps - app)

@Composable
private fun DayChip(day: DayOfWeek, isSelected: Boolean, onClick: () -> Unit) {
    val fullName = day.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
    FilterChip(
        selected = isSelected,
        onClick = onClick,
        label = { Text(dayName(day)) },
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = fullName },
    )
}

@Composable
private fun TimeRow(label: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    val context = LocalContext.current
    NavigationRow(label, timeText(time)) {
        TimePickerDialog(
            context,
            { _, hour, minute -> onChange(LocalTime.of(hour, minute)) },
            time.hour,
            time.minute,
            DateFormat.is24HourFormat(context),
        ).show()
    }
}
