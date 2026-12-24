package sh.hnet.watch.settings.bluetooth

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import java.text.Collator
import java.text.NumberFormat
import kotlinx.coroutines.delay
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.BluetoothKind
import sh.hnet.watch.settings.ui.EditableRow
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow
import sh.hnet.watch.settings.ui.switchValue
import sh.hnet.watch.settings.ui.TextEntrySpec
import sh.hnet.watch.settings.ui.TextEntryState
import android.bluetooth.BluetoothDevice
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.filter
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.BluetoothControl
import sh.hnet.watch.settings.ui.FailurePopup

/** A name typed for the watch or a device (SPEC §2.3): words capitalized, Done. */
private fun nameSpec(hint: String) = TextEntrySpec(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_DONE, hint)

/** Typed names: trimmed, at most 30 characters; empty keeps the old one (SPEC §3.2.7). */
internal fun cleanName(typed: String): String? = typed.trim().take(MAX_NAME).takeIf { it.isNotEmpty() }

/**
 * Bluetooth (SPEC §3.2.7): the switch, the paired devices (connected first, then A–Z), pairing a new one. The watch's name only in About (owner, 16 Dec 2026: one value, one place; it names the watch for Bluetooth too).
 */
@Composable
fun BluetoothScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val state by app.bluetooth.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val collator = remember(locale) { Collator.getInstance(locale) }
    val devices = state.paired.sortedWith(compareByDescending<PairedDevice> { it.connected }.thenComparator { a, b -> collator.compare(a.item.name, b.item.name) })
    SettingsList(stringResource(R.string.title_bluetooth)) { spec ->
        item {
            SwitchRow(stringResource(R.string.title_bluetooth), state.switch.on, app.bluetooth::setEnabled, spec, value = switchValue(state.switch, R.string.state_on_m, R.string.state_off_m), enabled = !state.switch.busy)
        }
        if (!state.enabled) return@SettingsList
        items(devices, key = { it.item.address }) { device ->
            NavRow(
                label = device.item.name,
                spec = spec,
                onClick = { go(Route.BluetoothDevice(device.item.address)) },
                value = deviceState(device),
                icon = kindIcon(device.item.kind),
                iconTint = if (device.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (devices.isEmpty()) {
            item { StaticLine(stringResource(R.string.msg_no_paired), spec) }
        }
        item { NavRow(stringResource(R.string.button_pair_new), spec, onClick = { go(Route.BluetoothNew) }, icon = R.drawable.ic_add, labelLines = 2) }
    }
}

@Composable
private fun deviceState(device: PairedDevice): String {
    if (device.connection.busy) return stringResource(if (device.connection.on) R.string.label_connecting else R.string.label_disconnecting)
    if (!device.connected) return stringResource(R.string.label_not_connected)
    val connected = stringResource(R.string.label_connected)
    val battery = device.battery ?: return connected
    val locale = LocalConfiguration.current.locales[0]
    return stringResource(R.string.value_state_battery, connected, NumberFormat.getPercentInstance(locale).format(battery / 100.0))
}

/** The device's type icon (SPEC §3.2.7). */
@DrawableRes
internal fun kindIcon(kind: BluetoothKind): Int = when (kind) {
    BluetoothKind.HEADPHONES -> R.drawable.ic_headphones
    BluetoothKind.HEART_RATE -> R.drawable.ic_favorite
    BluetoothKind.SPEAKER -> R.drawable.ic_speaker
    BluetoothKind.WATCH -> R.drawable.ic_watch
    BluetoothKind.PHONE -> R.drawable.ic_smartphone
    BluetoothKind.OTHER -> R.drawable.ic_bluetooth
}

/**
 * A new device (SPEC §3.2.7): while open the watch is visible (renewed every 120 s, connectable only again on leaving) and discovery runs, starting again when it ends; named devices are listed as they come; a tap pairs (the pairing screens are `BluetoothPairingActivity`'s). Paired, or Bluetooth turned off: back to the list.
 *
 * From the tap until the other device answers (owner's test, 16 Dec 2026: about 3 s, with nothing on screen) the device's row says "Parowanie…" and the others wait. A bond that ends before any pairing screen came up shows "Nie sparowano" here; after one, that screen tells; either way the list goes on searching.
 */
@Composable
fun BluetoothNewScreen(app: SettingsApplication, onDone: () -> Unit) {
    val state by app.bluetooth.state.collectAsStateWithLifecycle()
    val found by app.bluetooth.found.collectAsStateWithLifecycle()
    var pairing by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val control = app.bluetooth.control
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Whether the tapped device's pairing screen came up: after it, that screen tells how the bond ended
    var asked by remember { mutableStateOf(false) }
    fun failedBeforeAsking() {
        if (!asked) failed = true
        pairing = null
    }
    // For the screen's whole life, so a bond's end right after the tap isn't missed (review)
    LaunchedEffect(Unit) {
        context.broadcasts(BluetoothDevice.ACTION_PAIRING_REQUEST, BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            .filter { pairing != null && BluetoothControl.addressOf(it) == pairing }
            .collect { intent ->
                when {
                    intent.action == BluetoothDevice.ACTION_PAIRING_REQUEST -> asked = true
                    BluetoothControl.bondState(intent) == BluetoothDevice.BOND_NONE -> failedBeforeAsking()
                }
            }
    }
    LaunchedEffect(pairing) {
        val address = pairing ?: return@LaunchedEffect
        // Android drops a bond that fails to start (another one under way) without a broadcast: BOND_NONE to BOND_NONE isn't sent (`BondStateMachine.sendIntent`; review)
        delay(BOND_START_MS)
        if (!control.isBonding(address) && !control.isBonded(address)) failedBeforeAsking()
    }
    DisposableEffect(Unit) {
        app.bluetooth.startDiscovery()
        onDispose {
            control.cancelDiscovery()
        }
    }
    // Visible while the screen is seen, not once it was left with the crown (review); renewed before the alarm that ends it
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                while (true) {
                    app.bluetooth.makeVisible(VISIBLE_S)
                    delay((VISIBLE_S - RENEW_BEFORE_S) * 1000L)
                }
            } finally {
                app.bluetooth.endVisible()
            }
        }
    }
    LaunchedEffect(state.discovering, state.enabled, pairing) {
        // Not while a device pairs: discovery slows the bond down or breaks it (review)
        if (state.enabled && !state.discovering && pairing == null) app.bluetooth.continueDiscovery()
    }
    LaunchedEffect(state.enabled, state.paired, pairing) {
        if (!state.enabled || state.paired.any { it.item.address == pairing }) onDone()
    }
    SettingsList(stringResource(R.string.title_new_device)) { spec ->
        item { StaticLine(stringResource(R.string.label_visible_as, state.name), spec) }
        items(found, key = { it.address }) { device ->
            NavRow(
                label = device.name,
                spec = spec,
                onClick = {
                    asked = false
                    pairing = device.address
                    control.cancelDiscovery()
                    if (!control.createBond(device.address)) failedBeforeAsking()
                },
                value = if (device.address == pairing) stringResource(R.string.label_pairing) else null,
                icon = kindIcon(device.kind),
                iconTint = MaterialTheme.colorScheme.onSurface,
                enabled = pairing == null,
            )
        }
        if (state.discovering) {
            item { StaticLine(stringResource(R.string.label_scanning), spec) }
        }
    }
    FailurePopup(failed, stringResource(R.string.msg_not_paired), onDismiss = { failed = false })
}

/**
 * A paired device (SPEC §3.2.7): "Połączenie" connects or disconnects it, "Nazwa" renames it; "Zapomnij" asks first (it can't be undone), then unpairs and goes back. No list of profiles.
 */
@Composable
fun BluetoothDeviceScreen(app: SettingsApplication, address: String, onGone: () -> Unit) {
    val state by app.bluetooth.state.collectAsStateWithLifecycle()
    val device = state.paired.firstOrNull { it.item.address == address }
    var asking by remember { mutableStateOf(false) }
    // Nothing to connect (no audio on the device, as a phone): said at once rather than "Łączenie…" for nothing
    var cantConnect by remember { mutableStateOf(false) }
    // The name the question shows, kept while it fades out
    var asked by remember { mutableStateOf("") }
    val aliasEntry = remember { TextEntryState() }
    LaunchedEffect(device == null, state.enabled) {
        // Unpaired elsewhere (or the device went away): back to the list
        if (state.enabled && device == null && !app.bluetooth.control.isBonded(address)) onGone()
    }
    device ?: return
    val hint = stringResource(R.string.label_name)
    SettingsList(
        title = device.item.name,
        edgeButton = {
            EdgeButton(
                onClick = {
                    asked = device.item.name
                    asking = true
                },
                colors = ButtonDefaults.filledTonalButtonColors(),
            ) { Text(stringResource(R.string.button_forget)) }
        },
    ) { spec ->
        item { SwitchRow(stringResource(R.string.label_connection), device.connection.on, { on -> if (!app.bluetooth.setConnected(address, on) && on) cantConnect = true }, spec, value = deviceState(device), enabled = !device.connection.busy) }
        item {
            EditableRow(
                label = stringResource(R.string.label_name),
                value = device.item.name,
                entry = aliasEntry,
                entrySpec = nameSpec(hint),
                initial = device.item.name,
                onAction = { typed -> cleanName(typed)?.let { app.bluetooth.control.setAlias(address, it) } },
                spec = spec,
            )
        }
    }
    AlertDialog(
        visible = asking,
        onDismissRequest = { asking = false },
        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.dialog_forget_title, asked)) },
        text = { Text(stringResource(R.string.dialog_forget_device_text)) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    asking = false
                    app.bluetooth.control.removeBond(address)
                    onGone()
                },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { asking = false }) },
    )
    FailurePopup(cantConnect, stringResource(R.string.label_not_connected), onDismiss = { cantConnect = false })
}

private const val MAX_NAME = 30
private const val VISIBLE_S = 120
private const val RENEW_BEFORE_S = 15

/** A bond under way within this after the tap, or it never started. */
private const val BOND_START_MS = 3_000L
