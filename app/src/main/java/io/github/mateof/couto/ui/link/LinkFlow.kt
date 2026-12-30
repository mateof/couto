package io.github.mateof.couto.ui.link

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.trebello.AddressResult
import io.github.mateof.couto.trebello.PairResult
import io.github.mateof.couto.trebello.PairingCode
import io.github.mateof.couto.trebello.ServerAddress
import io.github.mateof.couto.trebello.readInvite
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

private enum class LinkStep { CHOOSE, SCAN, WRITE, CONFIRM, LINKED }

private data class Target(val server: ServerAddress, val code: String)

private class InviteDraft {
    var url by mutableStateOf("")
    var code by mutableStateOf("")
    var addressProblem by mutableStateOf<Int?>(null)
    var isCodeWrong by mutableStateOf(false)

    fun check(): Target? {
        val address = ServerAddress.parse(url)
        val normalized = PairingCode.normalize(code)
        addressProblem = when (address) {
            is AddressResult.Valid -> null
            AddressResult.Malformed -> R.string.link_address_wrong
            AddressResult.NotEncrypted -> R.string.link_address_not_encrypted
        }
        isCodeWrong = normalized == null
        return if (address is AddressResult.Valid && normalized != null) Target(address.address, normalized) else null
    }
}

@Composable
fun LinkFlow(onBack: () -> Unit, onDone: () -> Unit, isSkippable: Boolean = false) {
    val context = LocalContext.current
    val draft = remember { InviteDraft() }
    var step by remember { mutableStateOf(LinkStep.CHOOSE) }
    var target by remember { mutableStateOf<Target?>(null) }
    var isCameraMissing by remember { mutableStateOf(false) }
    val writeInstead = {
        isCameraMissing = true
        step = LinkStep.WRITE
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) step = LinkStep.SCAN else writeInstead()
    }
    val goBack = {
        if (step == LinkStep.CHOOSE) onBack() else step = LinkStep.CHOOSE
    }
    BackHandler(onBack = if (step == LinkStep.LINKED) onDone else goBack)

    when (step) {
        LinkStep.CHOOSE -> ChoosePage(
            onBack = onBack.takeUnless { isSkippable },
            onSkip = onBack.takeIf { isSkippable },
            onScan = {
                val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                if (hasPermission == PackageManager.PERMISSION_GRANTED) {
                    step = LinkStep.SCAN
                } else {
                    permission.launch(Manifest.permission.CAMERA)
                }
            },
            onWrite = {
                isCameraMissing = false
                step = LinkStep.WRITE
            },
        )
        LinkStep.SCAN -> ScanPage(goBack, writeInstead, onWrite = { step = LinkStep.WRITE }) { url, code ->
            draft.url = url
            draft.code = code
            target = draft.check()
            step = if (target == null) LinkStep.WRITE else LinkStep.CONFIRM
        }
        LinkStep.WRITE -> WritePage(draft, isCameraMissing, goBack) {
            target = draft.check()
            if (target != null) step = LinkStep.CONFIRM
        }
        LinkStep.CONFIRM -> target?.let { ConfirmPage(it, goBack) { step = LinkStep.LINKED } }
        LinkStep.LINKED -> Page(stringResource(R.string.link_title), onBack = null) {
            StatusCard(R.drawable.ic_check, stringResource(R.string.link_done), stringResource(R.string.link_done_text))
            PrimaryButton(stringResource(R.string.next), onClick = onDone)
        }
    }
}

@Composable
private fun ChoosePage(onBack: (() -> Unit)?, onSkip: (() -> Unit)?, onScan: () -> Unit, onWrite: () -> Unit) {
    Page(stringResource(R.string.link_title), onBack) {
        SupportText(stringResource(R.string.link_text))
        PrimaryButton(stringResource(R.string.link_scan), onClick = onScan)
        PrimaryButton(stringResource(R.string.link_write), onClick = onWrite)
        if (onSkip != null) SecondaryButton(stringResource(R.string.link_skip), onClick = onSkip)
    }
}

@Composable
private fun ScanPage(onBack: () -> Unit, onUnavailable: () -> Unit, onWrite: () -> Unit, onInvite: (String, String) -> Unit) {
    var isForeign by remember { mutableStateOf(false) }
    Page(stringResource(R.string.link_scan), onBack) {
        SupportText(stringResource(R.string.link_scan_text))
        QrScanner(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds(),
            onRead = { text ->
                val invite = readInvite(text)
                if (invite == null) isForeign = true else onInvite(invite.url, invite.code)
            },
            onUnavailable = onUnavailable,
        )
        if (isForeign) ErrorText(R.string.link_scan_foreign)
        SecondaryButton(stringResource(R.string.link_write), onClick = onWrite)
    }
}

@Composable
private fun WritePage(draft: InviteDraft, isCameraMissing: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    Page(stringResource(R.string.link_write), onBack) {
        if (isCameraMissing) SupportText(stringResource(R.string.link_no_camera))
        SupportText(stringResource(R.string.link_write_text))
        OutlinedTextField(
            value = draft.url,
            onValueChange = {
                draft.url = it
                draft.addressProblem = null
            },
            label = { Text(stringResource(R.string.link_address)) },
            isError = draft.addressProblem != null,
            supportingText = { Text(stringResource(draft.addressProblem ?: R.string.link_address_example)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.code,
            onValueChange = {
                draft.code = it
                draft.isCodeWrong = false
            },
            label = { Text(stringResource(R.string.link_code)) },
            isError = draft.isCodeWrong,
            supportingText = { Text(stringResource(if (draft.isCodeWrong) R.string.link_code_wrong else R.string.link_code_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(stringResource(R.string.next), onClick = onNext)
    }
}

@Composable
private fun ConfirmPage(target: Target, onBack: () -> Unit, onLinked: () -> Unit) {
    val app = LocalContext.current.couto
    val scope = rememberCoroutineScope()
    var isLinking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val hasRules = remember { app.store.state.value.rules != RuleSet() }

    BackHandler(enabled = isLinking) {}
    Page(stringResource(R.string.link_confirm_title), onBack.takeUnless { isLinking }) {
        SupportText(stringResource(R.string.link_confirm_text))
        Text(target.server.host, style = MaterialTheme.typography.titleMedium)
        if (!target.server.isEncrypted) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.link_http_title), stringResource(R.string.link_http_text))
        }
        if (hasRules) {
            StatusCard(R.drawable.ic_info, stringResource(R.string.link_replace_title), stringResource(R.string.link_replace_text))
        }
        problem?.let { ErrorText(it) }
        PrimaryButton(
            text = stringResource(if (isLinking) R.string.link_linking else R.string.link_action),
            enabled = !isLinking,
        ) {
            isLinking = true
            problem = null
            scope.launch {
                val result = app.scope.async { app.trebello.pair(target.server, target.code) }.await()
                isLinking = false
                if (result == PairResult.LINKED) onLinked() else problem = result.text()
            }
        }
    }
}

@StringRes
private fun PairResult.text(): Int = when (this) {
    PairResult.LINKED -> R.string.link_done
    PairResult.WRONG_CODE -> R.string.link_code_expired
    PairResult.NO_CONNECTION -> R.string.link_no_connection
    PairResult.TOO_MANY_ATTEMPTS -> R.string.link_too_many
    PairResult.NOT_SAVED -> R.string.link_not_saved
    PairResult.UNEXPECTED_ANSWER -> R.string.link_unexpected
}

@Composable
private fun ErrorText(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
}
