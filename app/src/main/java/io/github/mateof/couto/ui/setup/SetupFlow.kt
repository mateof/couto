package io.github.mateof.couto.ui.setup

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.child.VisibilityContent
import io.github.mateof.couto.ui.child.VisibleData
import io.github.mateof.couto.ui.pin.NewPinFlow
import kotlinx.coroutines.launch

private enum class SetupStep { WELCOME, USAGE_ACCESS, BATTERY, PIN, VISIBILITY }

private data class Secrets(val pin: String, val recoveryCode: String)

@Composable
fun SetupFlow(hasUsageAccess: Boolean, isBatteryUnrestricted: Boolean, data: VisibleData, onFinish: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(SetupStep.WELCOME) }
    var secrets by remember { mutableStateOf<Secrets?>(null) }
    var isFinishing by remember { mutableStateOf(false) }
    var hasFailedToSave by remember { mutableStateOf(false) }

    when (step) {
        SetupStep.WELCOME -> Page(stringResource(R.string.welcome_title), onBack = null) {
            SupportText(stringResource(R.string.welcome_text))
            SupportText(stringResource(R.string.welcome_adult))
            PrimaryButton(stringResource(R.string.start)) { step = SetupStep.USAGE_ACCESS }
        }
        SetupStep.USAGE_ACCESS -> {
            BackHandler { step = SetupStep.WELCOME }
            UsageAccessPage(hasUsageAccess, onBack = { step = SetupStep.WELCOME }) { step = SetupStep.BATTERY }
        }
        SetupStep.BATTERY -> {
            BackHandler { step = SetupStep.USAGE_ACCESS }
            BatteryPage(isBatteryUnrestricted, onBack = { step = SetupStep.USAGE_ACCESS }) { step = SetupStep.PIN }
        }
        SetupStep.PIN -> NewPinFlow(onBack = { step = SetupStep.BATTERY }) { pin, recoveryCode ->
            secrets = Secrets(pin, recoveryCode)
            step = SetupStep.VISIBILITY
        }
        SetupStep.VISIBILITY -> Page(stringResource(R.string.visibility_title), onBack = null) {
            BackHandler {}
            VisibilityContent(data)
            if (hasFailedToSave) {
                StatusCard(R.drawable.ic_info, stringResource(R.string.storage_full_title), stringResource(R.string.setup_not_saved))
            }
            PrimaryButton(stringResource(R.string.finish), enabled = !isFinishing) {
                isFinishing = true
                onFinish()
                secrets?.let {
                    scope.launch {
                        hasFailedToSave = !ParentControl(context).completeSetup(it.pin, it.recoveryCode)
                        isFinishing = false
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageAccessPage(hasAccess: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    Page(stringResource(R.string.access_title), onBack) {
        SupportText(stringResource(R.string.access_text))
        if (hasAccess) {
            StatusCard(R.drawable.ic_check, stringResource(R.string.access_granted), stringResource(R.string.access_granted_text))
        } else {
            UsageAccessButton()
        }
        PrimaryButton(stringResource(R.string.next), enabled = hasAccess, onClick = onNext)
    }
}

@Composable
private fun BatteryPage(isUnrestricted: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    Page(stringResource(R.string.battery_title), onBack) {
        SupportText(stringResource(R.string.battery_text))
        if (isUnrestricted) {
            StatusCard(R.drawable.ic_check, stringResource(R.string.access_granted), stringResource(R.string.battery_granted_text))
        } else {
            SecondaryButton(stringResource(R.string.battery_allow)) {
                context.startActivity(BatteryExemption.request(context))
            }
        }
        PrimaryButton(stringResource(R.string.next), onClick = onNext)
    }
}

@Composable
fun UsageAccessButton() {
    val context = LocalContext.current
    SecondaryButton(stringResource(R.string.open_settings)) {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        context.startActivity(if (direct.resolveActivity(context.packageManager) != null) direct else list)
    }
}
