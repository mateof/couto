package io.github.mateof.couto.ui.parent

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.engine.DailyLimit
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.ChoiceRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.minutesText
import java.time.Duration

private const val MINUTES_IN_A_DAY = 24 * 60
private val extraAmounts = listOf(15L, 30L, 60L).map(Duration::ofMinutes)

class LimitDraft(limit: DailyLimit?) {
    var weekday by mutableStateOf(limit?.weekdayMinutes?.toString().orEmpty())
    var weekend by mutableStateOf(limit?.weekendMinutes?.toString().orEmpty())

    val isValid: Boolean
        get() = listOf(weekday, weekend).all { it.isEmpty() || it.toIntOrNull() in 0..MINUTES_IN_A_DAY }

    fun toLimit(): DailyLimit? =
        DailyLimit(weekday.toIntOrNull(), weekend.toIntOrNull())
            .takeUnless { it.weekdayMinutes == null && it.weekendMinutes == null }
}

@Composable
fun LimitFields(draft: LimitDraft) {
    MinutesField(stringResource(R.string.limit_weekday), draft.weekday) { draft.weekday = it }
    MinutesField(stringResource(R.string.limit_weekend), draft.weekend) { draft.weekend = it }
}

@Composable
private fun MinutesField(label: String, value: String, onChange: (String) -> Unit) {
    val minutes = value.toIntOrNull()
    val isWrong = value.isNotEmpty() && minutes !in 0..MINUTES_IN_A_DAY
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> onChange(typed.filter(Char::isDigit).take(4)) },
        label = { Text(label) },
        isError = isWrong,
        supportingText = {
            Text(
                when {
                    isWrong -> stringResource(R.string.limit_wrong)
                    minutes == null -> stringResource(R.string.no_limit)
                    else -> minutesText(minutes)
                },
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun TotalLimitScreen(current: DailyLimit?, onBack: () -> Unit) {
    val control = ParentControl(LocalContext.current)
    val draft = remember { LimitDraft(current) }
    Page(stringResource(R.string.total_limit), onBack) {
        SupportText(stringResource(R.string.total_limit_text))
        LimitFields(draft)
        PrimaryButton(stringResource(R.string.save), enabled = draft.isValid) {
            control.changeRules { it.copy(totalLimit = draft.toLimit()) }
            onBack()
        }
    }
}

@Composable
fun ExtraTimeScreen(state: LocalState, snapshot: DeviceSnapshot?, onBack: () -> Unit) {
    val control = ParentControl(LocalContext.current)
    val decision = snapshot?.decision
    val hasTotal = decision?.totalRemaining != null
    val apps = decision?.remainingByApp?.keys.orEmpty().sorted()
    var target by remember { mutableStateOf(if (hasTotal) null else apps.firstOrNull()) }

    Page(stringResource(R.string.extra_time), onBack) {
        if (!hasTotal && apps.isEmpty()) {
            SupportText(stringResource(R.string.extra_nothing))
            return@Page
        }
        SupportText(stringResource(R.string.extra_text))
        val left = if (target == null) decision?.totalRemaining else decision?.remainingByApp?.get(target)
        SectionTitle(stringResource(R.string.extra_left, durationText(left ?: Duration.ZERO)))
        extraAmounts.forEach { amount ->
            SecondaryButton(stringResource(R.string.extra_add, durationText(amount))) {
                control.grantExtraTime(target, amount)
            }
        }
        SectionTitle(stringResource(R.string.extra_for))
        InfoCard {
            if (hasTotal) ChoiceRow(stringResource(R.string.extra_all), target == null) { target = null }
            apps.forEach { app -> ChoiceRow(appLabel(app), target == app) { target = app } }
        }
    }
}
