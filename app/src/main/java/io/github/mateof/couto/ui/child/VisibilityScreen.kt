package io.github.mateof.couto.ui.child

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mateof.couto.R
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.durationText
import java.time.Duration

data class VisibleData(val installedApps: Int, val usedToday: Duration?, val notices: Int, val server: String?)

@Composable
fun VisibilityScreen(data: VisibleData, onBack: () -> Unit) {
    Page(stringResource(R.string.visibility_title), onBack) { VisibilityContent(data) }
}

@Composable
fun ColumnScope.VisibilityContent(data: VisibleData) {
    SupportText(data.server?.let { stringResource(R.string.visibility_linked, it) } ?: stringResource(R.string.visibility_text))
    SectionTitle(stringResource(R.string.visibility_yes))
    InfoCard {
        SupportText(pluralStringResource(R.plurals.visible_apps, data.installedApps, data.installedApps))
        SupportText(
            if (data.usedToday == null) {
                stringResource(R.string.visible_usage_off)
            } else {
                stringResource(R.string.visible_usage, durationText(data.usedToday))
            },
        )
        SupportText(pluralStringResource(R.plurals.visible_notices, data.notices, data.notices))
        if (data.server != null) {
            SupportText(stringResource(R.string.visible_state))
            SupportText(stringResource(R.string.visible_requests))
            SupportText(stringResource(R.string.visible_location))
        }
    }
    SectionTitle(stringResource(R.string.visibility_no))
    InfoCard {
        SupportText(stringResource(R.string.hidden_conversations))
        SupportText(stringResource(R.string.hidden_typing))
        SupportText(stringResource(R.string.hidden_screen))
        if (data.server == null) SupportText(stringResource(R.string.hidden_location))
    }
}
