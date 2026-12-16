package sh.hnet.watch.settings.apps

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import java.text.NumberFormat
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.AppActions
import sh.hnet.watch.settings.system.AppControl
import sh.hnet.watch.settings.system.AppSizes
import sh.hnet.watch.settings.system.Grant
import sh.hnet.watch.settings.system.Storage
import sh.hnet.watch.settings.system.Usage
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SwitchRow

/** A size as the watch shows it ("64 MB", "4,2 GB"): Android's short format in the language. */
@Composable
private fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** An app's size, loaded off the main thread for its row (the list shows at once, sizes follow). */
@Composable
private fun appSize(app: SettingsApplication, packageName: String): AppSizes? {
    val sizes by produceState<AppSizes?>(null, packageName) {
        value = withContext(Dispatchers.IO) { app.appControl.sizes(packageName) }
    }
    return sizes
}

/**
 * Apps (SPEC §3.5, S16): storage, permissions and special access, then every app A–Z with its size (owner's D25 A: with a launcher entry or installed by the user), "Pokaż systemowe" at the end.
 */
@Composable
fun AppsScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var showSystem by remember { mutableStateOf(false) }
    val apps by produceState<List<App>?>(null, showSystem, locale) {
        value = withContext(Dispatchers.IO) { app.apps.listed(locale, showSystem, app.appControl.hiddenModules()) }
    }
    val storage by produceState<Storage?>(null) {
        value = withContext(Dispatchers.IO) { app.appControl.storage() }
    }
    SettingsList(stringResource(R.string.title_apps)) { spec ->
        item {
            NavRow(
                stringResource(R.string.label_storage),
                spec,
                onClick = { go(Route.Storage) },
                value = storage?.let { stringResource(R.string.value_storage_free, sizeText(it.free), sizeText(it.total)) },
                icon = R.drawable.ic_hard_drive,
            )
        }
        item { NavRow(stringResource(R.string.title_permissions), spec, onClick = { go(Route.Permissions) }, icon = R.drawable.ic_shield) }
        item { NavRow(stringResource(R.string.title_special_access), spec, onClick = { go(Route.SpecialAccess) }, icon = R.drawable.ic_key, labelLines = 2) }
        items(apps.orEmpty(), key = { it.packageName }) { entry ->
            NavRow(
                entry.label,
                spec,
                onClick = { go(Route.AppInfo(entry.packageName)) },
                value = appSize(app, entry.packageName)?.let { sizeText(it.total) },
                labelLines = 2,
                iconContent = { AppIcon(entry.packageName) { app.apps.icon(entry.packageName) } },
            )
        }
        item { SwitchRow(stringResource(R.string.label_show_system), showSystem, { showSystem = it }, spec, labelLines = 2) }
    }
}

/** The system's and the apps' share of the storage (SPEC §3.5): "System" as AOSP counts it – used, less the apps and the shared files. */
private data class StorageUse(val used: Long, val total: Long, val system: Long, val apps: List<Pair<App, Long>>)

/** Storage (SPEC §3.5, S16): used of total over a bar, then the largest: the system first, then the apps by size. */
@Composable
fun StorageScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val use by produceState<StorageUse?>(null, locale) {
        value = withContext(Dispatchers.IO) {
            val storage = app.appControl.storage() ?: return@withContext null
            val hidden = app.appControl.hiddenModules()
            // Every package counts towards what apps take; the list shows those of the apps list
            val all = app.apps.listed(locale, showSystem = true, hidden = hidden).map { it to (app.appControl.sizes(it.packageName)?.total ?: 0L) }
            val listed = app.apps.listed(locale, showSystem = false, hidden = hidden).map { it.packageName }.toSet()
            val system = (storage.used - all.sumOf { it.second } - app.appControl.sharedBytes()).coerceAtLeast(0L)
            StorageUse(storage.used, storage.total, system, all.filter { it.first.packageName in listed }.sortedByDescending { it.second })
        }
    }
    SettingsList(stringResource(R.string.label_storage)) { spec ->
        val current = use ?: return@SettingsList
        item {
            Column(Modifier.fillMaxWidth().transformedHeight(this, spec), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.value_storage_used, sizeText(current.used), sizeText(current.total)), textAlign = TextAlign.Center)
                LinearProgressIndicator(progress = { if (current.total > 0) current.used.toFloat() / current.total else 0f }, modifier = Modifier.fillMaxWidth())
            }
        }
        item { NavRow(stringResource(R.string.title_system), spec, onClick = {}, value = sizeText(current.system), icon = R.drawable.ic_settings) }
        items(current.apps, key = { it.first.packageName }) { (entry, bytes) ->
            NavRow(
                entry.label,
                spec,
                onClick = { go(Route.AppInfo(entry.packageName)) },
                value = sizeText(bytes),
                labelLines = 2,
                iconContent = { AppIcon(entry.packageName) { app.apps.icon(entry.packageName) } },
            )
        }
    }
}

/** What an app page shows (SPEC §3.5, S17), read off the main thread and again after each action. */
private data class AppPage(
    val app: App,
    val version: String?,
    val canOpen: Boolean,
    val notificationsOn: Boolean,
    val permissions: List<String>,
    val sizes: AppSizes?,
    val actions: AppActions,
)

/** The questions of an app page (SPEC §3.5), each an `AskDialog` with the confirm in error colors. */
private enum class Question { FORCE_STOP, UNINSTALL, UNINSTALL_UPDATES, DISABLE, CLEAR_DATA }

suspend fun AppControl.awaitCanForceStop(packageName: String): Boolean = suspendCancellableCoroutine { done -> canForceStop(packageName) { if (done.isActive) done.resume(it) } }

suspend fun AppControl.awaitUninstall(packageName: String): Boolean = suspendCancellableCoroutine { done -> uninstall(packageName) { if (done.isActive) done.resume(it) } }

suspend fun AppControl.awaitClearCache(packageName: String): Boolean = suspendCancellableCoroutine { done -> clearCache(packageName) { if (done.isActive) done.resume(it) } }

suspend fun AppControl.awaitClearData(packageName: String): Boolean = suspendCancellableCoroutine { done -> clearData(packageName) { if (done.isActive) done.resume(it) } }

/** The app's share of the battery since the last charge (the usage screen's numbers, `BatteryStats`), or null when it used none worth showing. */
private fun batteryShare(app: SettingsApplication, uid: Int): Double? =
    app.battery.usage().filterIsInstance<Usage.App>().filter { it.uid == uid }.sumOf { it.percent }.takeIf { it >= 1.0 }

/**
 * An app (SPEC §3.5, S17): its icon, name and version; Open, notifications, permissions, storage, battery, then force stop, uninstall (or its updates), disable or enable. Destructive actions ask first; an uninstalled app leaves the page ([onGone]).
 */
@Composable
fun AppScreen(app: SettingsApplication, packageName: String, go: (Route) -> Unit, onGone: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var version by remember { mutableIntStateOf(0) }
    val page by produceState<AppPage?>(null, packageName, version) {
        value = withContext(Dispatchers.IO) {
            val found = app.apps.find(packageName) ?: return@withContext null
            AppPage(
                app = found,
                version = app.appControl.version(packageName),
                canOpen = app.appControl.launchIntent(packageName) != null,
                notificationsOn = app.notifications.appOn(packageName, found.uid),
                permissions = app.permissions.appGroups(packageName).filter { it.grant != Grant.ASK && it.grant != Grant.DENIED }
                    .mapNotNull { group -> app.permissions.groups().firstOrNull { it.name == group.group }?.label },
                sizes = app.appControl.sizes(packageName),
                actions = app.appControl.actions(packageName),
            )
        }
    }
    // The slow parts on their own, so the page shows at once (review): Android's ordered restart query, a battery statistics pass
    val canForceStop by produceState(false, packageName, version) {
        value = withContext(Dispatchers.IO) { app.appControl.awaitCanForceStop(packageName) }
    }
    val battery by produceState<Double?>(null, packageName) {
        value = withContext(Dispatchers.IO) { app.apps.find(packageName)?.let { batteryShare(app, it.uid) } }
    }
    var question by remember { mutableStateOf<Question?>(null) }
    var failed by remember { mutableStateOf(false) }
    var cantOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val current = page
    fun act(block: suspend () -> Boolean, gone: Boolean = false) {
        question = null
        scope.launch {
            val done = withContext(Dispatchers.IO) { block() }
            if (!done) failed = true
            if (done && gone) onGone() else version++
        }
    }
    SettingsList(current?.app?.label.orEmpty()) { spec ->
        if (current == null) return@SettingsList
        item {
            Column(Modifier.fillMaxWidth().transformedHeight(this, spec), horizontalAlignment = Alignment.CenterHorizontally) {
                LargeAppIcon(app, packageName)
                current.version?.let { Text(stringResource(R.string.value_version, it), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1) }
            }
        }
        if (current.canOpen) {
            item {
                NavRow(stringResource(R.string.button_open), spec, onClick = {
                    val launch = app.appControl.launchIntent(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        if (launch != null) context.startActivity(launch) else cantOpen = true
                    } catch (_: ActivityNotFoundException) {
                        cantOpen = true
                    }
                }, icon = R.drawable.ic_open_in_new)
            }
        }
        item {
            NavRow(
                stringResource(R.string.label_notifications),
                spec,
                onClick = { go(Route.AppNotification(packageName)) },
                value = stringResource(if (current.notificationsOn) R.string.state_on_n else R.string.state_off_n),
                icon = R.drawable.ic_notifications,
            )
        }
        item {
            NavRow(
                stringResource(R.string.title_permissions),
                spec,
                onClick = { go(Route.AppPermissions(packageName)) },
                value = current.permissions.joinToString(", ").ifEmpty { stringResource(R.string.value_none) },
                icon = R.drawable.ic_shield,
            )
        }
        item { NavRow(stringResource(R.string.label_storage), spec, onClick = { go(Route.AppStorage(packageName)) }, value = current.sizes?.let { sizeText(it.total) }, icon = R.drawable.ic_hard_drive) }
        battery?.let { share ->
            item {
                NavRow(
                    stringResource(R.string.title_battery),
                    spec,
                    onClick = { go(Route.BatteryOptimization) },
                    value = stringResource(R.string.value_battery_since, NumberFormat.getPercentInstance(locale).format(share / 100)),
                    icon = R.drawable.ic_battery_full,
                )
            }
        }
        item { NavRow(stringResource(R.string.label_force_stop), spec, onClick = { question = Question.FORCE_STOP }, enabled = canForceStop, icon = R.drawable.ic_block, labelLines = 2) }
        if (current.actions.uninstall) {
            item { NavRow(stringResource(R.string.label_uninstall), spec, onClick = { question = Question.UNINSTALL }, icon = R.drawable.ic_delete, iconTint = MaterialTheme.colorScheme.error) }
        }
        if (current.actions.uninstallUpdates) {
            item { NavRow(stringResource(R.string.label_uninstall_updates), spec, onClick = { question = Question.UNINSTALL_UPDATES }, icon = R.drawable.ic_delete, iconTint = MaterialTheme.colorScheme.error, labelLines = 2) }
        }
        if (current.actions.disable) {
            item { NavRow(stringResource(R.string.label_disable), spec, onClick = { question = Question.DISABLE }, icon = R.drawable.ic_block) }
        }
        if (current.actions.enable) {
            item { NavRow(stringResource(R.string.label_enable), spec, onClick = { act({ app.appControl.setEnabled(packageName, true); true }) }, icon = R.drawable.ic_check_circle) }
        }
    }
    val label = current?.app?.label.orEmpty()
    val asked = question
    AskDialog(
        visible = asked != null && asked != Question.CLEAR_DATA,
        title = when (asked) {
            Question.UNINSTALL -> stringResource(R.string.dialog_uninstall_title, label)
            Question.UNINSTALL_UPDATES -> stringResource(R.string.dialog_uninstall_updates_title, label)
            Question.DISABLE -> stringResource(R.string.dialog_disable_title, label)
            else -> stringResource(R.string.dialog_force_stop_title, label)
        },
        text = when (asked) {
            Question.UNINSTALL -> stringResource(R.string.dialog_uninstall_text)
            Question.UNINSTALL_UPDATES -> stringResource(R.string.dialog_uninstall_updates_text)
            Question.DISABLE -> stringResource(R.string.dialog_disable_text)
            else -> stringResource(R.string.dialog_force_stop_text)
        },
        icon = if (asked == Question.UNINSTALL || asked == Question.UNINSTALL_UPDATES) R.drawable.ic_delete else R.drawable.ic_block,
        onDismiss = { question = null },
        onConfirm = {
            when (asked) {
                Question.FORCE_STOP -> act({ app.appControl.forceStop(packageName); true })
                Question.UNINSTALL -> act({ app.appControl.awaitUninstall(packageName) }, gone = true)
                Question.UNINSTALL_UPDATES -> act({ app.appControl.awaitUninstall(packageName) })
                Question.DISABLE -> act({ app.appControl.setEnabled(packageName, false); true })
                else -> question = null
            }
        },
    )
    FailurePopup(failed, stringResource(R.string.msg_failed), onDismiss = { failed = false })
    FailurePopup(cantOpen, stringResource(R.string.msg_cant_open), onDismiss = { cantOpen = false })
}

/** An app's icon at the head of its page (S17): 32 dp, loaded off the main thread. */
@Composable
private fun LargeAppIcon(app: SettingsApplication, packageName: String) {
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) { app.apps.icon(packageName)?.toBitmap()?.asImageBitmap() }
    }
    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(32.dp)) }
}

/** An app's storage (SPEC §3.5, S17): the app and its data; clearing the cache acts at once, clearing the data asks. */
@Composable
fun AppStorageScreen(app: SettingsApplication, packageName: String) {
    var version by remember { mutableIntStateOf(0) }
    val sizes by produceState<AppSizes?>(null, packageName, version) {
        value = withContext(Dispatchers.IO) { app.appControl.sizes(packageName) }
    }
    val label by produceState("", packageName) {
        value = withContext(Dispatchers.IO) { app.apps.find(packageName)?.label.orEmpty() }
    }
    // What clearing offers (AOSP's `AppStorageSettings`): the app's own storage screen when it has one, else clearing, unless the app forbids it
    val manageSpace by produceState<Intent?>(null, packageName) {
        value = withContext(Dispatchers.IO) { app.appControl.manageSpaceIntent(packageName) }
    }
    val canClear by produceState(false, packageName) {
        value = withContext(Dispatchers.IO) { app.appControl.canClearData(packageName) }
    }
    val context = LocalContext.current
    var cantOpen by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun act(block: suspend () -> Boolean) {
        asking = false
        scope.launch {
            if (!withContext(Dispatchers.IO) { block() }) failed = true
            version++
        }
    }
    SettingsList(stringResource(R.string.label_storage)) { spec ->
        val current = sizes ?: return@SettingsList
        item { NavRow(stringResource(R.string.label_app_size), spec, onClick = {}, value = sizeText(current.app)) }
        item { NavRow(stringResource(R.string.label_data), spec, onClick = {}, value = sizeText(current.data)) }
        item {
            NavRow(stringResource(R.string.label_clear_cache), spec, onClick = { act { app.appControl.awaitClearCache(packageName) } }, value = sizeText(current.cache), enabled = current.cache > 0, labelLines = 2)
        }
        val own = manageSpace
        when {
            own != null -> item {
                NavRow(stringResource(R.string.label_manage_space), spec, onClick = {
                    try {
                        context.startActivity(own)
                    } catch (_: ActivityNotFoundException) {
                        cantOpen = true
                    }
                }, labelLines = 2)
            }
            canClear -> item {
                NavRow(stringResource(R.string.label_clear_data), spec, onClick = { asking = true }, icon = R.drawable.ic_delete, iconTint = MaterialTheme.colorScheme.error, enabled = current.data > 0)
            }
        }
    }
    AskDialog(
        visible = asking,
        title = stringResource(R.string.dialog_clear_data_title, label),
        text = stringResource(R.string.dialog_clear_data_text),
        icon = R.drawable.ic_delete,
        onDismiss = { asking = false },
        onConfirm = { act { app.appControl.awaitClearData(packageName) } },
    )
    FailurePopup(failed, stringResource(R.string.msg_failed), onDismiss = { failed = false })
    FailurePopup(cantOpen, stringResource(R.string.msg_cant_open), onDismiss = { cantOpen = false })
}
