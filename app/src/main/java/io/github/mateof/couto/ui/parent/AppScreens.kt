package io.github.mateof.couto.ui.parent

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mateof.couto.R
import io.github.mateof.couto.control.ParentControl
import io.github.mateof.couto.couto
import io.github.mateof.couto.data.LocalState
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.NewApps
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.ui.AppRow
import io.github.mateof.couto.ui.ChoiceRow
import io.github.mateof.couto.ui.InfoCard
import io.github.mateof.couto.ui.Page
import io.github.mateof.couto.ui.PageFrame
import io.github.mateof.couto.ui.PrimaryButton
import io.github.mateof.couto.ui.SectionTitle
import io.github.mateof.couto.ui.SupportText
import io.github.mateof.couto.ui.SwitchRow
import io.github.mateof.couto.ui.appLabel
import io.github.mateof.couto.ui.child.appRuleText

@Composable
fun AppsScreen(state: LocalState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val control = ParentControl(context)
    val rules = state.rules
    val catalog = context.couto.catalog
    val apps = remember(state.inventory, rules.apps) {
        catalog.controllable.sortedWith(
            compareByDescending<String> { isUnreviewed(state, it) }.thenBy { catalog.label(it).lowercase() },
        )
    }
    PageFrame(stringResource(R.string.apps), onBack) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                SwitchRow(stringResource(R.string.block_new_apps), rules.newAppsOrDefault == NewApps.BLOCK) { isOn ->
                    control.changeRules { it.copy(newApps = if (isOn) NewApps.BLOCK else NewApps.ALLOW) }
                }
            }
            items(apps, key = { it }) { app ->
                val detail = if (isUnreviewed(state, app)) stringResource(R.string.unreviewed) else appRuleText(rules, app)
                AppRow(app, detail) { onOpen(app) }
            }
        }
    }
}

private fun isUnreviewed(state: LocalState, app: String) =
    app in state.inventory.unreviewed && app !in state.rules.apps

@Composable
fun AppRuleScreen(app: String, state: LocalState, onBack: () -> Unit) {
    val control = ParentControl(LocalContext.current)
    var access by remember {
        mutableStateOf(state.rules.apps[app] ?: AppAccess.ALLOWED.takeUnless { app in state.inventory.unreviewed })
    }
    val limit = remember { LimitDraft(state.rules.appLimits[app]) }

    Page(appLabel(app), onBack) {
        if (isUnreviewed(state, app)) SupportText(stringResource(R.string.unreviewed_text))
        InfoCard {
            ChoiceRow(stringResource(R.string.access_allowed), access == AppAccess.ALLOWED) { access = AppAccess.ALLOWED }
            ChoiceRow(
                stringResource(R.string.access_always),
                access == AppAccess.ALWAYS,
                stringResource(R.string.access_always_text),
            ) { access = AppAccess.ALWAYS }
            ChoiceRow(stringResource(R.string.access_blocked), access == AppAccess.BLOCKED) { access = AppAccess.BLOCKED }
        }
        if (access == AppAccess.ALLOWED) {
            SectionTitle(stringResource(R.string.app_limit))
            LimitFields(limit)
        }
        PrimaryButton(stringResource(R.string.save), enabled = access != null && limit.isValid) {
            access?.let { chosen -> control.changeRules { it.withApp(app, chosen, limit) } }
            onBack()
        }
    }
}

private fun RuleSet.withApp(app: String, access: AppAccess, limit: LimitDraft): RuleSet {
    val daily = limit.toLimit().takeIf { access == AppAccess.ALLOWED }
    return copy(
        apps = apps + (app to access),
        appLimits = if (daily == null) appLimits - app else appLimits + (app to daily),
    )
}
