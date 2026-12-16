package sh.hnet.watch.settings.access

import android.content.ComponentName
import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.apps.App
import sh.hnet.watch.settings.system.OpAccess
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow

/** A row of an app-op special access: its title and symbol (SPEC §8). */
fun OpAccess.title(): Int = when (this) {
    OpAccess.WRITE_SETTINGS -> R.string.special_write
    OpAccess.OVERLAY -> R.string.special_overlay
    OpAccess.USAGE -> R.string.special_usage
    OpAccess.INSTALL -> R.string.special_install
    OpAccess.ALL_FILES -> R.string.special_all_files
}

private fun OpAccess.icon(): Int = when (this) {
    OpAccess.WRITE_SETTINGS -> R.drawable.ic_edit
    OpAccess.OVERLAY -> R.drawable.ic_layers
    OpAccess.USAGE -> R.drawable.ic_bar_chart
    OpAccess.INSTALL -> R.drawable.ic_install_mobile
    OpAccess.ALL_FILES -> R.drawable.ic_folder
}

/** The counts of the special access rows, read once per opening. */
private data class Counts(val listeners: Int, val dnd: Int, val battery: Int, val ops: Map<OpAccess, Int>)

/** An app by package for a list row: its name, or the package itself when Android can't tell. */
private fun SettingsApplication.appOf(packageName: String): App = apps.find(packageName) ?: App(packageName, 0, packageName)

private fun sortedApps(app: SettingsApplication, packageNames: Collection<String>, locale: Locale): List<App> {
    val collator = java.text.Collator.getInstance(locale)
    return packageNames.distinct().map(app::appOf).sortedWith { a, b -> collator.compare(a.label, b.label) }
}

/**
 * Special access (SPEC §3.5, S18; owner's D28 A adds all files access): each row with the number of apps allowed. Settings runs as the system uid (LOGIKA-3 §0), so notification and Do not disturb access work as in AOSP.
 */
@Composable
fun SpecialAccessScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val counts by produceState<Counts?>(null) {
        value = withContext(Dispatchers.IO) {
            val access = app.access
            Counts(
                listeners = access.listeners().count { it.granted },
                dnd = access.dndApps().count { access.dndGranted(it) },
                battery = access.unoptimized().size,
                ops = OpAccess.entries.associateWith { kind -> access.apps(kind).count { access.allowed(kind, it) } },
            )
        }
    }
    SettingsList(stringResource(R.string.title_special_access)) { spec ->
        val current = counts
        item {
            NavRow(stringResource(R.string.special_notifications), spec, onClick = { go(Route.Listeners) }, value = current?.let { pluralStringResource(R.plurals.value_app_count, it.listeners, it.listeners) }, icon = R.drawable.ic_notifications, labelLines = 2)
        }
        item {
            NavRow(stringResource(R.string.label_dnd), spec, onClick = { go(Route.DndAccess) }, value = current?.let { pluralStringResource(R.plurals.value_app_count, it.dnd, it.dnd) }, icon = R.drawable.ic_do_not_disturb_on, labelLines = 2)
        }
        item {
            NavRow(stringResource(R.string.special_battery), spec, onClick = { go(Route.BatteryOptimization) }, value = current?.let { pluralStringResource(R.plurals.value_app_count, it.battery, it.battery) }, icon = R.drawable.ic_battery_full, labelLines = 2)
        }
        items(OpAccess.entries, key = { it.name }) { kind ->
            val count = current?.ops?.get(kind)
            NavRow(stringResource(kind.title()), spec, onClick = { go(Route.OpAccessApps(kind)) }, value = count?.let { pluralStringResource(R.plurals.value_app_count, it, it) }, icon = kind.icon(), labelLines = 2)
        }
    }
}

/** A special access list's row: an app (or a listener of it) and its switch; [fixed] ones can't be changed. */
private data class AccessRow(val key: String, val app: App, val on: Boolean, val fixed: Boolean)

@Composable
private fun AccessList(app: SettingsApplication, title: String, rows: List<AccessRow>?, onChange: (AccessRow, Boolean) -> Unit) {
    SettingsList(title) { spec ->
        if (rows != null && rows.isEmpty()) item { StaticLine(stringResource(R.string.msg_no_apps), spec) }
        items(rows.orEmpty(), key = { it.key }) { row ->
            SwitchRow(
                row.app.label,
                row.on,
                { onChange(row, it) },
                spec,
                labelLines = 2,
                enabled = !row.fixed,
                iconContent = { AppIcon(row.app.packageName) { app.apps.icon(row.app.packageName) } },
            )
        }
    }
}

/** Notification access (SPEC §3.5): every listener; the launcher's on and fixed. Granting asks, as AOSP warns: the app will see every notification. */
@Composable
fun ListenersScreen(app: SettingsApplication) {
    val locale = LocalConfiguration.current.locales[0]
    var version by remember { mutableIntStateOf(0) }
    val rows by produceState<List<AccessRow>?>(null, version, locale) {
        value = withContext(Dispatchers.IO) {
            val collator = java.text.Collator.getInstance(locale)
            app.access.listeners().map { AccessRow(it.component.flattenToString(), app.appOf(it.component.packageName), it.granted, it.fixed) }.sortedWith { a, b -> collator.compare(a.app.label, b.app.label) }
        }
    }
    var asked by remember { mutableStateOf<AccessRow?>(null) }
    val scope = rememberCoroutineScope()
    fun set(row: AccessRow, on: Boolean) {
        asked = null
        scope.launch {
            withContext(Dispatchers.IO) { ComponentName.unflattenFromString(row.key)?.let { app.access.setListener(it, on) } }
            version++
        }
    }
    AccessList(app, stringResource(R.string.special_notifications), rows) { row, on -> if (on) asked = row else set(row, false) }
    AskDialog(
        visible = asked != null,
        title = stringResource(R.string.dialog_listener_title, asked?.app?.label.orEmpty()),
        text = stringResource(R.string.dialog_listener_text),
        icon = R.drawable.ic_notifications,
        onDismiss = { asked = null },
        onConfirm = { asked?.let { set(it, true) } },
    )
}

/** Do not disturb access (SPEC §3.5): apps that ask for it; apps with notification access have it through that (fixed). Granting asks; taking it asks too, since it deletes the app's schedules. */
@Composable
fun DndAccessScreen(app: SettingsApplication) {
    val locale = LocalConfiguration.current.locales[0]
    var version by remember { mutableIntStateOf(0) }
    val rows by produceState<List<AccessRow>?>(null, version, locale) {
        value = withContext(Dispatchers.IO) {
            sortedApps(app, app.access.dndApps(), locale).map {
                val fixed = app.access.dndFixed(it.packageName)
                AccessRow(it.packageName, it, fixed || app.access.dndGranted(it.packageName), fixed)
            }
        }
    }
    var asked by remember { mutableStateOf<Pair<AccessRow, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    AccessList(app, stringResource(R.string.label_dnd), rows) { row, on -> asked = row to on }
    val question = asked
    AskDialog(
        visible = question != null,
        title = if (question?.second == false) stringResource(R.string.dialog_dnd_revoke_title, question.first.app.label) else stringResource(R.string.dialog_dnd_title, question?.first?.app?.label.orEmpty()),
        text = stringResource(if (question?.second == false) R.string.dialog_dnd_revoke_text else R.string.dialog_dnd_text),
        icon = R.drawable.ic_do_not_disturb_on,
        onDismiss = { asked = null },
        onConfirm = {
            asked = null
            if (question != null) {
                scope.launch {
                    withContext(Dispatchers.IO) { app.access.setDnd(question.first.app.packageName, question.second) }
                    version++
                }
            }
        },
    )
}

/** No battery optimization (SPEC §3.5, LOGIKA-3 §3): the apps list's apps and every exempt one; the system's exemptions on and fixed. */
@Composable
fun BatteryOptimizationScreen(app: SettingsApplication) {
    val locale = LocalConfiguration.current.locales[0]
    var version by remember { mutableIntStateOf(0) }
    val rows by produceState<List<AccessRow>?>(null, version, locale) {
        value = withContext(Dispatchers.IO) {
            val exempt = app.access.unoptimized()
            val bySystem = app.access.unoptimizedBySystem()
            val listed = app.apps.listed(locale, showSystem = false, hidden = app.appControl.hiddenModules()).map { it.packageName }
            sortedApps(app, (listed + exempt).filter { it != app.packageName && app.apps.find(it) != null }, locale).map {
                AccessRow(it.packageName, it, it.packageName in exempt, it.packageName in bySystem)
            }
        }
    }
    val scope = rememberCoroutineScope()
    AccessList(app, stringResource(R.string.special_battery), rows) { row, on ->
        scope.launch {
            withContext(Dispatchers.IO) { app.access.setUnoptimized(row.app.packageName, on) }
            version++
        }
    }
}

/** An app-op special access (SPEC §3.5): the apps that ask for it, each with its switch. */
@Composable
fun OpAccessScreen(app: SettingsApplication, access: OpAccess) {
    val locale = LocalConfiguration.current.locales[0]
    var version by remember { mutableIntStateOf(0) }
    val rows by produceState<List<AccessRow>?>(null, access, version, locale) {
        value = withContext(Dispatchers.IO) {
            sortedApps(app, app.access.apps(access), locale).map { AccessRow(it.packageName, it, app.access.allowed(access, it.packageName), fixed = false) }
        }
    }
    val scope = rememberCoroutineScope()
    AccessList(app, stringResource(access.title()), rows) { row, on ->
        scope.launch {
            withContext(Dispatchers.IO) { app.access.setAllowed(access, row.app.packageName, on) }
            version++
        }
    }
}

/** One app's app-op special access (an app's own request, `package:` data, as AOSP's per-app pages): the app's switch alone. */
@Composable
fun OpAccessAppScreen(app: SettingsApplication, access: OpAccess, packageName: String) {
    var version by remember { mutableIntStateOf(0) }
    val rows by produceState<List<AccessRow>?>(null, access, packageName, version) {
        value = withContext(Dispatchers.IO) {
            val found = app.apps.find(packageName)
            listOfNotNull(found?.takeIf { packageName in app.access.apps(access) }?.let { AccessRow(packageName, it, app.access.allowed(access, packageName), fixed = false) })
        }
    }
    val scope = rememberCoroutineScope()
    AccessList(app, stringResource(access.title()), rows) { current, on ->
        scope.launch {
            withContext(Dispatchers.IO) { app.access.setAllowed(access, current.app.packageName, on) }
            version++
        }
    }
}
