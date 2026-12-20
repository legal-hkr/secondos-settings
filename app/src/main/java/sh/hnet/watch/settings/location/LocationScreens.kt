package sh.hnet.watch.settings.location

import android.location.LocationManager
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.apps.App
import sh.hnet.watch.settings.permissions.appRows
import sh.hnet.watch.settings.permissions.listedApps
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.AppGroup
import sh.hnet.watch.settings.system.LocationControl
import sh.hnet.watch.settings.system.PermissionControl
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SectionHeader
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow

/** Location on or off, from Android's broadcast (the launcher or an app may change it too), followed while a screen shows it. */
class LocationState(app: SettingsApplication, private val control: LocationControl, private val scope: CoroutineScope) {
    val enabled: StateFlow<Boolean> = app.broadcasts(LocationManager.MODE_CHANGED_ACTION)
        .map { }
        .onStart { emit(Unit) }
        .map { control.enabled }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), control.enabled)

    fun setEnabled(on: Boolean) {
        scope.launch(Dispatchers.IO) { control.setEnabled(on) }
    }
}

/** An app's recent use of location: when, as "10 min temu", "Wczoraj" or "Teraz" (SPEC §3.7). */
private data class Recent(val app: App, val time: Long)

/**
 * Location (SPEC §3.7, S19): the switch ("GPS"), the apps that used location in the last 24 h, and the apps with access and their choice; a tap opens the permission's page.
 */
@Composable
fun LocationScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val enabled by app.locationState.enabled.collectAsStateWithLifecycle()
    val recent by produceState<List<Recent>?>(null, enabled) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            app.location.recent(now).mapNotNull { use -> app.apps.find(use.packageName)?.let { Recent(it, use.time) } }
        }
    }
    val access by produceState<List<Pair<App, AppGroup>>?>(null, locale) {
        value = withContext(Dispatchers.IO) {
            listedApps(app, locale).mapNotNull { entry -> app.permissions.appGroup(entry.packageName, PermissionControl.LOCATION)?.let { entry to it } }
        }
    }
    SettingsList(stringResource(R.string.title_location)) { spec ->
        item { SwitchRow(stringResource(R.string.title_location), enabled, app.locationState::setEnabled, spec, value = stringResource(R.string.label_gps)) }
        item { SectionHeader(stringResource(R.string.label_recent), spec) }
        val uses = recent
        if (uses != null && uses.isEmpty()) item { StaticLine(stringResource(R.string.value_none), spec) }
        items(uses.orEmpty(), key = { "recent:" + it.app.packageName }) { use ->
            val now = System.currentTimeMillis()
            NavRow(
                use.app.label,
                spec,
                onClick = { go(Route.AppPermission(use.app.packageName, PermissionControl.LOCATION)) },
                value = if (now - use.time < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.value_now) else DateUtils.getRelativeTimeSpanString(use.time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(),
                labelLines = 2,
                iconContent = { AppIcon(use.app.packageName) { app.apps.icon(use.app.packageName) } },
            )
        }
        item { SectionHeader(stringResource(R.string.label_access), spec) }
        appRows(app, access, go, spec)
    }
}

/** The main list's value: "Włączona" or "Wyłączona" (SPEC §3.1). */
@Composable
fun locationValue(app: SettingsApplication): String {
    val enabled by app.locationState.enabled.collectAsStateWithLifecycle()
    return stringResource(if (enabled) R.string.state_on_f else R.string.state_off_f)
}
