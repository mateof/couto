package io.github.mateof.couto.ui.parent

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.engine.InForce
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.durationText
import io.github.mateof.couto.ui.pin.PinGate
import java.time.Duration

private val openings = listOf(Duration.ofMinutes(15), Duration.ofHours(1))

@Composable
fun AdminUnlockFlow(inForce: InForce, onClose: () -> Unit) {
    var isAdmin by remember { mutableStateOf(false) }
    if (isAdmin) UnlockOptions(inForce, onClose, onClose) else PinGate(onClose) { isAdmin = true }
}

@Composable
fun UnlockOptions(inForce: InForce, onBack: () -> Unit, onDone: () -> Unit) {
    val control = ParentControl(LocalContext.current)

    fun open(choice: UnlockChoice) {
        control.open(choice, inForce)
        onDone()
    }

    BackHandler(onBack = onBack)
    Page(stringResource(R.string.unlock_title), onBack) {
        SupportText(stringResource(R.string.unlock_text))
        openings.forEach { duration ->
            SecondaryButton(stringResource(R.string.unlock_for, durationText(duration))) { open(UnlockChoice.For(duration)) }
        }
        SecondaryButton(stringResource(R.string.unlock_until_next)) { open(UnlockChoice.UntilNextSchedule) }
        if (inForce.mainReason != null) {
            SectionTitle(stringResource(R.string.unlock_without_end))
            SupportText(stringResource(R.string.unlock_without_end_text))
            SecondaryButton(stringResource(R.string.unlock_until_locked_again)) { open(UnlockChoice.UntilLockedAgain) }
        }
        SectionTitle(stringResource(R.string.pause_rules))
        SupportText(stringResource(R.string.pause_rules_text))
        SecondaryButton(stringResource(R.string.pause_rules)) { open(UnlockChoice.PauseRules) }
    }
}
