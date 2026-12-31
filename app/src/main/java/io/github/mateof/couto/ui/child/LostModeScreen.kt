package io.github.mateof.couto.ui.child

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.engine.LostMode
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SecondaryButton

@Composable
fun LostModeScreen(
    lostMode: LostMode,
    isTracked: Boolean,
    isInCall: Boolean,
    onReturnToCall: () -> Unit,
    onCallFamily: ((String) -> Unit)?,
    onEmergencyCall: (() -> Unit)?,
    onUnlock: () -> Unit,
) {
    val phone = lostMode.phone
    Notice(
        icon = R.drawable.ic_location,
        title = stringResource(R.string.lost_title),
        text = lostMode.message.orEmpty(),
        location = LocationNotices(isTracked, locatedAt = null),
        actions = {
            if (isInCall) SecondaryButton(stringResource(R.string.return_to_call), onClick = onReturnToCall)
            if (phone != null && onCallFamily != null) {
                PrimaryButton(stringResource(R.string.lost_call, phone)) { onCallFamily(phone) }
            }
            if (onEmergencyCall != null) SecondaryButton(stringResource(R.string.lock_emergency), onClick = onEmergencyCall)
            TextButton(onClick = onUnlock, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.unlock_as_admin), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
        },
    ) {
        if (phone != null && onCallFamily == null) {
            Text(phone, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        }
    }
}
