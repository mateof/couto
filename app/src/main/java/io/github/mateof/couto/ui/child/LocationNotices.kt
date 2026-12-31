package io.github.mateof.couto.ui.child

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.couto
import io.github.mateof.couto.monitor.DeviceSnapshot
import io.github.mateof.couto.ui.StatusCard
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.timeText
import java.time.Instant

data class LocationNotices(val isTracked: Boolean, val locatedAt: Instant?)

@Composable
fun Context.locationNotices(snapshot: DeviceSnapshot?): LocationNotices {
    val sharing by couto.location.sharing.collectAsState()
    val state by couto.store.state.collectAsState()
    return LocationNotices(sharing.tracking != null, snapshot?.let { state.askedLocationToShow(it.now.toInstant()) })
}

@Composable
fun LocationCards(notices: LocationNotices) {
    if (notices.isTracked) StatusCard(R.drawable.ic_location, stringResource(R.string.tracking_title), stringResource(R.string.tracking_text))
    if (notices.locatedAt != null) {
        StatusCard(R.drawable.ic_location, stringResource(R.string.asked_location_title), stringResource(R.string.asked_location_at, askedText(notices.locatedAt)))
    }
}

@Composable
fun LocationLines(notices: LocationNotices) {
    if (notices.isTracked) LocationLine(stringResource(R.string.tracking_title))
    if (notices.locatedAt != null) LocationLine(stringResource(R.string.asked_location_line, askedText(notices.locatedAt)))
}

@Composable
private fun LocationLine(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_location), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        SupportText(text, modifier = Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun askedText(askedAt: Instant): String =
    if (DateUtils.isToday(askedAt.toEpochMilli())) {
        timeText(askedAt)
    } else {
        DateUtils.formatDateTime(LocalContext.current, askedAt.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    }
