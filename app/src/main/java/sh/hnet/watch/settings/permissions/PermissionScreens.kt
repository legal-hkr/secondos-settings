package sh.hnet.watch.settings.permissions

import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.drawable.toBitmap
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.lazy.TransformationSpec
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.apps.App
import sh.hnet.watch.settings.system.AppGroup
import sh.hnet.watch.settings.system.Grant
import sh.hnet.watch.settings.system.PermissionGroup
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow

/** A state's words (SPEC §8): the choice on a page, the state in a list. */
fun choiceText(grant: Grant): Int = when (grant) {
    Grant.ALWAYS -> R.string.perm_always
    Grant.WHILE_IN_USE -> R.string.perm_while_in_use
    Grant.ALLOWED -> R.string.perm_allow
    Grant.ONCE -> R.string.perm_once
    Grant.ASK -> R.string.perm_ask
    Grant.DENIED -> R.string.perm_deny
}

fun stateText(grant: Grant): Int = when (grant) {
    Grant.ALWAYS -> R.string.perm_always
    Grant.WHILE_IN_USE -> R.string.perm_while_in_use
    Grant.ALLOWED -> R.string.perm_allowed
    Grant.ONCE -> R.string.perm_once
    Grant.ASK -> R.string.perm_ask
    Grant.DENIED -> R.string.perm_denied
}

/** A permission group's icon (Android's own, as PermissionController shows it), at a row's icon size and in the theme's color. */
@Composable
private fun GroupIcon(app: SettingsApplication, group: String) {
    val icon by produceState<ImageBitmap?>(null, group) {
        value = withContext(Dispatchers.IO) { app.permissions.groupIcon(group)?.toBitmap()?.asImageBitmap() }
    }
    icon?.let { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
}

/** The apps the permission lists cover: the apps list's (owner's D25 A), without Settings itself. */
fun listedApps(app: SettingsApplication, locale: Locale): List<App> =
    app.apps.listed(locale, showSystem = false, hidden = app.appControl.hiddenModules()).filter { it.packageName != app.packageName }

/** Permissions (SPEC §3.5, S18): each group some app asks for, with the number of apps allowed it. */
@Composable
fun PermissionsScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val groups by produceState<List<Pair<PermissionGroup, Int>>?>(null, locale) {
        value = withContext(Dispatchers.IO) {
            val apps = listedApps(app, locale).map { it.packageName }
            app.permissions.groups().mapNotNull { group ->
                val asking = apps.filter { app.permissions.requests(it, group.name) }
                if (asking.isEmpty()) null else group to app.permissions.allowedCount(group.name, asking)
            }
        }
    }
    SettingsList(stringResource(R.string.title_permissions)) { spec ->
        val list = groups
        if (list != null && list.isEmpty()) item { StaticLine(stringResource(R.string.msg_no_apps), spec) }
        items(list.orEmpty(), key = { it.first.name }) { (group, allowed) ->
            NavRow(
                group.label,
                spec,
                onClick = { go(Route.PermissionApps(group.name)) },
                value = pluralStringResource(R.plurals.value_app_count, allowed, allowed),
                labelLines = 2,
                iconContent = { GroupIcon(app, group.name) },
            )
        }
    }
}

/** A group's apps (SPEC §3.5, S19 "Dostęp"): every app that asks for it, with its state; a tap opens the app's page for it. */
@Composable
fun PermissionAppsScreen(app: SettingsApplication, group: String, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val label by produceState("", group) {
        value = withContext(Dispatchers.IO) { app.permissions.groups().firstOrNull { it.name == group }?.label.orEmpty() }
    }
    val apps by produceState<List<Pair<App, AppGroup>>?>(null, group, locale) {
        value = withContext(Dispatchers.IO) {
            listedApps(app, locale).mapNotNull { entry -> app.permissions.appGroup(entry.packageName, group)?.let { entry to it } }
        }
    }
    SettingsList(label) { spec ->
        appRows(app, apps, go, spec)
    }
}

/** The apps and their states, as the location screen lists them too (S19). */
fun TransformingLazyColumnScope.appRows(
    app: SettingsApplication,
    apps: List<Pair<App, AppGroup>>?,
    go: (Route) -> Unit,
    spec: TransformationSpec,
) {
    if (apps != null && apps.isEmpty()) item { StaticLine(stringResource(R.string.msg_no_apps), spec) }
    items(apps.orEmpty(), key = { it.first.packageName }) { (entry, state) ->
        NavRow(
            entry.label,
            spec,
            onClick = { go(Route.AppPermission(entry.packageName, state.group)) },
            value = stringResource(stateText(state.grant)),
            labelLines = 2,
            iconContent = { AppIcon(entry.packageName) { app.apps.icon(entry.packageName) } },
        )
    }
}

/** An app's permissions (SPEC §3.5, S18): its groups with their state, then Android 11's "remove permissions if unused" (owner's D28 A). */
@Composable
fun AppPermissionsScreen(app: SettingsApplication, packageName: String, go: (Route) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val label by produceState("", packageName) {
        value = withContext(Dispatchers.IO) { app.apps.find(packageName)?.label.orEmpty() }
    }
    val groups by produceState<List<Pair<PermissionGroup, AppGroup>>?>(null, packageName, version) {
        value = withContext(Dispatchers.IO) {
            val all = app.permissions.groups().associateBy { it.name }
            app.permissions.appGroups(packageName).mapNotNull { state -> all[state.group]?.let { it to state } }
        }
    }
    val autoRevoke by produceState(false, packageName, version) {
        value = withContext(Dispatchers.IO) { app.permissions.autoRevoke(packageName) }
    }
    val scope = rememberCoroutineScope()
    SettingsList(label.ifEmpty { stringResource(R.string.title_permissions) }) { spec ->
        val list = groups ?: return@SettingsList
        if (list.isEmpty()) item { StaticLine(stringResource(R.string.value_none), spec) }
        items(list, key = { it.first.name }) { (group, state) ->
            NavRow(
                group.label,
                spec,
                onClick = { go(Route.AppPermission(packageName, group.name)) },
                value = stringResource(stateText(state.grant)),
                enabled = !state.fixed,
                labelLines = 2,
                iconContent = { GroupIcon(app, group.name) },
            )
        }
        // Only where Android may take something away (`AutoRevokeStateLiveData`, review)
        if (list.any { it.second.revocable }) {
            item {
                SwitchRow(stringResource(R.string.label_auto_revoke), autoRevoke, { on ->
                    scope.launch {
                        withContext(Dispatchers.IO) { app.permissions.setAutoRevoke(packageName, on) }
                        version++
                    }
                }, spec, labelLines = 3)
            }
        }
    }
}

/**
 * A permission's page for one app (SPEC §3.5, S18): Android 11's choices for the group (`PermissionControl`); taking away a permission the system gave, or one of an app made for Android 5, asks first as Android's own page does. [onChanged]: the new state, for an app that opened the page from its permission request.
 */
@Composable
fun AppPermissionScreen(app: SettingsApplication, packageName: String, group: String, onChanged: (Grant) -> Unit = {}) {
    var version by remember { mutableIntStateOf(0) }
    val state by produceState<AppGroup?>(null, packageName, group, version) {
        value = withContext(Dispatchers.IO) { app.permissions.appGroup(packageName, group) }
    }
    val label by produceState("", group) {
        value = withContext(Dispatchers.IO) { app.permissions.groups().firstOrNull { it.name == group }?.label.orEmpty() }
    }
    val appLabel by produceState("", packageName) {
        value = withContext(Dispatchers.IO) { app.apps.find(packageName)?.label.orEmpty() }
    }
    var asked by remember { mutableStateOf<Grant?>(null) }
    val scope = rememberCoroutineScope()
    fun set(grant: Grant) {
        asked = null
        scope.launch {
            withContext(Dispatchers.IO) { app.permissions.set(packageName, group, grant) }
            onChanged(grant)
            version++
        }
    }
    SettingsList(label) { spec ->
        val current = state ?: return@SettingsList
        items(current.choices, key = { it.name }) { choice ->
            RadioRow(stringResource(choiceText(choice)), choice == current.grant, {
                when {
                    choice == current.grant || current.fixed -> Unit
                    current.askFirst && (choice == Grant.DENIED || choice == Grant.ASK) -> asked = choice
                    else -> set(choice)
                }
            }, spec)
        }
    }
    val legacy = state?.legacy == true
    AskDialog(
        visible = asked != null,
        title = stringResource(R.string.dialog_perm_revoke_title, appLabel),
        text = stringResource(if (legacy) R.string.dialog_perm_revoke_legacy else R.string.dialog_perm_revoke_default),
        icon = R.drawable.ic_shield,
        onDismiss = { asked = null },
        onConfirm = { asked?.let(::set) },
    )
}
