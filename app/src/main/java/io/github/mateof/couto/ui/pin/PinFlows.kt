package io.github.mateof.couto.ui.pin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.fillMaxWidth
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.NoticeType
import io.github.mateof.couto.security.CodeResult
import io.github.mateof.couto.security.PinResult
import io.github.mateof.couto.security.RecoveryCode
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.SwitchRow
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val ONE_SECOND_MILLIS = 1_000L

@Composable
fun PinGate(onBack: () -> Unit, onUseCode: (() -> Unit)? = null, onType: () -> Unit = {}, onOpen: () -> Unit) {
    var isRecovering by remember { mutableStateOf(false) }
    if (isRecovering) {
        RecoveryPage(onBack = { isRecovering = false }, onType, onDone = onOpen)
    } else {
        PinPage(onBack, onForgotten = { isRecovering = true }, onUseCode, onOpen)
    }
}

@Composable
private fun PinPage(onBack: () -> Unit, onForgotten: () -> Unit, onUseCode: (() -> Unit)?, onOpen: () -> Unit) {
    val vault = LocalContext.current.couto.pinVault
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var attemptsLeft by remember { mutableStateOf<Int?>(null) }
    var locked by remember { mutableStateOf(Duration.ZERO) }
    var isChecking by remember { mutableStateOf(false) }
    var isUnreadable by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            locked = withContext(Dispatchers.Default) { vault.lockRemaining() }
            delay(ONE_SECOND_MILLIS)
        }
    }

    fun check() {
        isChecking = true
        scope.launch {
            val result = withContext(Dispatchers.Default) { vault.verify(pin) }
            isChecking = false
            pin = ""
            when (result) {
                PinResult.Correct -> onOpen()
                PinResult.Unreadable -> isUnreadable = true
                is PinResult.Wrong -> attemptsLeft = result.attemptsLeft
                is PinResult.Locked -> {
                    attemptsLeft = null
                    locked = result.remaining
                }
            }
        }
    }

    BackHandler(onBack = onBack)
    Page(stringResource(R.string.pin_title), onBack) {
        SupportText(stringResource(R.string.pin_text))
        PinPad(
            pin = pin,
            message = when {
                isUnreadable -> stringResource(R.string.pin_unreadable)
                locked > Duration.ZERO -> stringResource(R.string.pin_locked, countdownText(locked))
                else -> attemptsLeft?.let { pluralStringResource(R.plurals.pin_wrong, it, it) }
            },
            isEnabled = !isChecking && locked == Duration.ZERO,
            confirmText = stringResource(R.string.pin_enter),
            onChange = { pin = it },
            onConfirm = ::check,
        )
        if (onUseCode != null) SecondaryButton(stringResource(R.string.use_code), onClick = onUseCode)
        TextButton(onClick = onForgotten) { Text(stringResource(R.string.pin_forgotten)) }
    }
}

fun countdownText(remaining: Duration): String {
    val seconds = remaining.plusMillis(ONE_SECOND_MILLIS - 1).seconds
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun RecoveryPage(onBack: () -> Unit, onType: () -> Unit, onDone: () -> Unit) {
    val app = LocalContext.current.couto
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<CodeResult?>(null) }
    var hasFailedToSave by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)
    if (hasFailedToSave) {
        NotSavedPage(onBack)
        return
    }
    if (result == CodeResult.CORRECT) {
        NewPinFlow(onBack = onBack) { pin, newCode ->
            scope.launch {
                if (withContext(Dispatchers.Default) { app.pinVault.save(pin, newCode) }) {
                    app.notices.add(NoticeType.RECOVERY_USED)
                    onDone()
                } else {
                    hasFailedToSave = true
                }
            }
        }
        return
    }
    Page(stringResource(R.string.recovery_title), onBack) {
        SupportText(stringResource(R.string.recovery_text))
        OutlinedTextField(
            value = code,
            onValueChange = {
                code = it
                result = null
                onType()
            },
            label = { Text(stringResource(R.string.recovery_label)) },
            isError = result != null,
            supportingText = {
                when (result) {
                    CodeResult.WRONG -> Text(stringResource(R.string.recovery_wrong))
                    CodeResult.UNREADABLE -> Text(stringResource(R.string.recovery_unreadable))
                    else -> Unit
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(stringResource(R.string.next), enabled = code.isNotBlank() && !isChecking) {
            isChecking = true
            scope.launch {
                result = withContext(Dispatchers.Default) { app.pinVault.checkRecoveryCode(code) }
                isChecking = false
            }
        }
    }
}

@Composable
fun NotSavedPage(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Page(stringResource(R.string.storage_full_title), onBack) { SupportText(stringResource(R.string.pin_not_saved)) }
}

@Composable
fun NewPinFlow(onBack: () -> Unit, onCreated: (pin: String, recoveryCode: String) -> Unit) {
    var chosen by remember { mutableStateOf<String?>(null) }
    var isConfirmed by remember { mutableStateOf(false) }
    val first = chosen
    when {
        first == null -> ChoosePinPage(onBack) { chosen = it }
        !isConfirmed -> ConfirmPinPage(first, onBack = { chosen = null }) { isConfirmed = true }
        else -> RecoveryCodePage { onCreated(first, it) }
    }
}

@Composable
private fun ChoosePinPage(onBack: () -> Unit, onChosen: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    BackHandler(onBack = onBack)
    Page(stringResource(R.string.new_pin_title), onBack) {
        SupportText(stringResource(R.string.new_pin_text))
        PinPad(pin, null, true, stringResource(R.string.next), { pin = it }) { onChosen(pin) }
    }
}

@Composable
private fun ConfirmPinPage(expected: String, onBack: () -> Unit, onConfirmed: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var isDifferent by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    Page(stringResource(R.string.repeat_pin_title), onBack) {
        SupportText(stringResource(R.string.repeat_pin_text))
        PinPad(
            pin = pin,
            message = if (isDifferent) stringResource(R.string.pin_different) else null,
            isEnabled = true,
            confirmText = stringResource(R.string.next),
            onChange = {
                pin = it
                isDifferent = false
            },
        ) {
            if (pin == expected) {
                onConfirmed()
            } else {
                pin = ""
                isDifferent = true
            }
        }
    }
}

@Composable
private fun RecoveryCodePage(onSaved: (String) -> Unit) {
    val code = remember { RecoveryCode.generate() }
    var isWrittenDown by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    BackHandler {}
    Page(stringResource(R.string.code_title), onBack = null) {
        SupportText(stringResource(R.string.code_text))
        Text(code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
        SwitchRow(stringResource(R.string.code_written), isWrittenDown) { isWrittenDown = it }
        PrimaryButton(stringResource(R.string.next), enabled = isWrittenDown && !isSaving) {
            isSaving = true
            onSaved(code)
        }
    }
}
