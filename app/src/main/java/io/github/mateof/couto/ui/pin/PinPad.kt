package io.github.mateof.couto.ui.pin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.security.pinLength
import io.github.mateof.couto.ui.PrimaryButton

private val digitRows = listOf("123", "456", "789")

@Composable
fun PinPad(
    pin: String,
    message: String?,
    isEnabled: Boolean,
    confirmText: String,
    onChange: (String) -> Unit,
    lengths: IntRange = pinLength,
    onConfirm: () -> Unit,
) {
    fun type(digit: Char) {
        if (pin.length < lengths.last) onChange(pin + digit)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PinDots(pin.length, lengths.first)
        Text(
            text = message.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.heightIn(min = 24.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        )
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            digitRows.forEach { row ->
                KeyRow { row.forEach { digit -> DigitKey(digit, isEnabled, Modifier.weight(1f), ::type) } }
            }
            KeyRow {
                Box(Modifier.weight(1f))
                DigitKey('0', isEnabled, Modifier.weight(1f), ::type)
                FilledTonalButton(
                    onClick = { onChange(pin.dropLast(1)) },
                    enabled = isEnabled && pin.isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.pin_delete))
                }
            }
            PrimaryButton(confirmText, enabled = isEnabled && pin.length in lengths, onClick = onConfirm)
        }
    }
}

@Composable
private fun KeyRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun DigitKey(digit: Char, isEnabled: Boolean, modifier: Modifier, onType: (Char) -> Unit) {
    FilledTonalButton(
        onClick = { onType(digit) },
        enabled = isEnabled,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.heightIn(min = 64.dp),
    ) {
        Text(digit.toString(), style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun PinDots(count: Int, fewest: Int) {
    val description = pluralStringResource(R.plurals.pin_digits, count, count)
    Row(
        modifier = Modifier
            .padding(vertical = 8.dp)
            .clearAndSetSemantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(maxOf(count, fewest)) { index ->
            val color = if (index < count) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(14.dp).background(color, CircleShape))
        }
    }
}
