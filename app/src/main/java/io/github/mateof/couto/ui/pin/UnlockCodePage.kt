package io.github.mateof.couto.ui.pin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.engine.UnlockChoice
import io.github.mateof.couto.security.PinResult
import io.github.mateof.couto.security.UNLOCK_CODE_LENGTH
import io.github.mateof.couto.security.UnlockAttempt
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.SupportText
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UnlockCodePage(onBack: () -> Unit, onOpen: (UnlockChoice) -> Unit) {
    val app = LocalContext.current.couto
    val scope = rememberCoroutineScope()
    var challenge by remember { mutableStateOf(app.unlockCodes.challenge()) }
    var code by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<UnlockAttempt?>(null) }
    var locked by remember { mutableStateOf(Duration.ZERO) }
    var isChecking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            locked = withContext(Dispatchers.Default) { app.pinVault.lockRemaining() }
            if (!isChecking) challenge = app.unlockCodes.challenge()
            delay(ONE_SECOND_MILLIS)
        }
    }

    fun check() {
        isChecking = true
        scope.launch {
            val attempt = withContext(Dispatchers.Default) {
                app.trebello.unlockKey()?.let { app.unlockCodes.open(challenge, code, it) } ?: UnlockAttempt.Failed(PinResult.Unreadable)
            }
            isChecking = false
            code = ""
            challenge = app.unlockCodes.challenge()
            failure = attempt
            if (attempt is UnlockAttempt.Opened) onOpen(attempt.choice)
            ((attempt as? UnlockAttempt.Failed)?.result as? PinResult.Locked)?.let { locked = it.remaining }
        }
    }

    BackHandler(onBack = onBack)
    Page(stringResource(R.string.use_code), onBack) {
        SupportText(stringResource(R.string.use_code_text))
        val spelled = challenge.toList().joinToString(" ")
        Text(
            text = challenge.chunked(3).joinToString(" "),
            style = MaterialTheme.typography.displaySmall,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = spelled },
        )
        PinPad(
            pin = code,
            message = if (locked > Duration.ZERO) stringResource(R.string.pin_locked, countdownText(locked)) else failure?.let { failureText(it) },
            isEnabled = !isChecking && locked == Duration.ZERO,
            confirmText = stringResource(R.string.unlock_action),
            onChange = { code = it },
            lengths = UNLOCK_CODE_LENGTH..UNLOCK_CODE_LENGTH,
            onConfirm = ::check,
        )
    }
}

@Composable
private fun failureText(attempt: UnlockAttempt): String? = when (attempt) {
    is UnlockAttempt.Opened -> null
    UnlockAttempt.Expired -> stringResource(R.string.use_code_expired)
    is UnlockAttempt.Failed -> when (val result = attempt.result) {
        is PinResult.Wrong -> pluralStringResource(R.plurals.use_code_wrong, result.attemptsLeft, result.attemptsLeft)
        PinResult.Unreadable -> stringResource(R.string.use_code_unreadable)
        PinResult.Correct, is PinResult.Locked -> null
    }
}
