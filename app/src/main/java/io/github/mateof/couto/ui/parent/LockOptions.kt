package io.github.mateof.couto.ui.parent

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.couto
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.timeText
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

private val lockDurations = listOf(Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofHours(2))
private val morning = LocalTime.of(7, 0)

@Composable
fun LockOptions(onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val control = ParentControl(context)
    val now = context.couto.time.now()
    val tomorrowMorning = now.toLocalDate().plusDays(1).atTime(morning).atZone(now.zone)

    fun lock(until: Instant?) {
        control.lock(until)
        onDone()
    }

    Page(stringResource(R.string.lock_action), onBack) {
        SupportText(stringResource(R.string.lock_options_text))
        PrimaryButton(stringResource(R.string.lock_without_end)) { lock(null) }
        lockDurations.forEach { duration ->
            SecondaryButton(durationText(duration)) { lock(context.couto.time.instant() + duration) }
        }
        SecondaryButton(stringResource(R.string.lock_until_tomorrow, timeText(tomorrowMorning))) {
            lock(tomorrowMorning.toInstant())
        }
    }
}
