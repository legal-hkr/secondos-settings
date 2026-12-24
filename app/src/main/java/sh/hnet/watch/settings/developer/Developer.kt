package sh.hnet.watch.settings.developer

import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import kotlinx.coroutines.flow.onStart
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.AdbControl
import sh.hnet.watch.settings.system.PairedComputer
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SuccessPopup
import sh.hnet.watch.settings.ui.SwitchRow

/** Android's animation scales (SPEC §3.10). */
private val SCALES = listOf(0f, 0.5f, 1f, 1.5f, 2f, 5f, 10f)

/** "0,5x", "1x", "Wyłączona" (SPEC §3.10). */
@Composable
private fun scaleText(scale: Float): String =
    if (scale == 0f) stringResource(R.string.value_scale_off) else stringResource(R.string.value_scale, java.text.NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0]).format(scale))

/**
 * Developer options (SPEC §3.10): the switch (off hides the section and returns to the main list), USB and wireless debugging, revoking authorizations, staying awake, taps and pointer, the animation scales. "Pokaż granice układu" left out (owner's D14).
 */
@Composable
fun DeveloperScreen(app: SettingsApplication, go: (Route) -> Unit, onOff: () -> Unit) {
    val switches by app.system.switches.collectAsStateWithLifecycle()
    var revoking by remember { mutableStateOf(false) }
    val system = app.system
    SettingsList(stringResource(R.string.title_developer)) { spec ->
        item {
            SwitchRow(stringResource(R.string.title_developer), switches.developer, { on ->
                system.setDeveloper(on)
                if (!on) onOff()
            }, spec, value = stringResource(if (switches.developer) R.string.state_on_n else R.string.state_off_n), labelLines = 2)
        }
        item { SwitchRow(stringResource(R.string.label_usb_debugging), switches.usbDebugging, { system.setUsbDebugging(it) }, spec, labelLines = 2) }
        item {
            NavRow(
                stringResource(R.string.title_wireless_debugging),
                spec,
                onClick = { go(Route.Wireless) },
                value = stringResource(if (switches.wifiDebugging) R.string.state_on_n else R.string.state_off_n),
                icon = R.drawable.ic_wifi,
                labelLines = 2,
            )
        }
        item { NavRow(stringResource(R.string.label_revoke), spec, onClick = { revoking = true }, icon = R.drawable.ic_block, labelLines = 2) }
        item { SwitchRow(stringResource(R.string.label_stay_awake), switches.stayAwake, { system.setStayAwake(it) }, spec, labelLines = 2) }
        item { SwitchRow(stringResource(R.string.label_show_taps), switches.showTaps, { system.setShowTaps(it) }, spec, labelLines = 2) }
        item { SwitchRow(stringResource(R.string.label_pointer), switches.pointer, { system.setPointer(it) }, spec, labelLines = 2) }
        listOf(
            Triple(Settings.Global.WINDOW_ANIMATION_SCALE, R.string.label_window_scale, switches.windowScale),
            Triple(Settings.Global.TRANSITION_ANIMATION_SCALE, R.string.label_transition_scale, switches.transitionScale),
            Triple(Settings.Global.ANIMATOR_DURATION_SCALE, R.string.label_animator_scale, switches.animatorScale),
        ).forEach { (name, label, value) ->
            item { NavRow(stringResource(label), spec, onClick = { go(Route.DeveloperScale(name)) }, value = scaleText(value), labelLines = 2) }
        }
    }
    AlertDialog(
        visible = revoking,
        onDismissRequest = { revoking = false },
        title = { Text(stringResource(R.string.dialog_revoke_title), textAlign = TextAlign.Center) },
        text = { Text(stringResource(R.string.dialog_revoke_text), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    app.adb.clearAuthorizations()
                    revoking = false
                },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { revoking = false }) },
    )
}

/** An animation scale's choices as `RadioButton`s (SPEC §3.10): its own screen (review: drawn over the list, the crown lost the list's focus). */
@Composable
fun ScaleScreen(app: SettingsApplication, setting: String, onDone: () -> Unit) {
    val switches by app.system.switches.collectAsStateWithLifecycle()
    val (label, current) = when (setting) {
        Settings.Global.WINDOW_ANIMATION_SCALE -> R.string.label_window_scale to switches.windowScale
        Settings.Global.TRANSITION_ANIMATION_SCALE -> R.string.label_transition_scale to switches.transitionScale
        else -> R.string.label_animator_scale to switches.animatorScale
    }
    SettingsList(stringResource(label)) { spec ->
        items(SCALES) { scale ->
            RadioButton(
                selected = scale == current,
                onSelect = {
                    app.system.setScale(setting, scale)
                    onDone()
                },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                label = { Text(scaleText(scale)) },
            )
        }
    }
}

/** Wireless debugging's state: the port while it runs, the paired computers; again with each of the system's broadcasts. */
private data class Wireless(val port: Int?, val computers: List<PairedComputer>)

/**
 * Wireless debugging (SPEC §3.10): the switch needs a Wi-Fi connection ("Wymaga Wi-Fi" without one), the address and port, pairing by code, the paired computers (a tap asks to forget one).
 */
@Composable
fun WirelessScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val context = LocalContext.current
    val switches by app.system.switches.collectAsStateWithLifecycle()
    val wifi by app.wifi.state.collectAsStateWithLifecycle()
    val adb = app.adb
    val wireless by produceState(Wireless(null, emptyList()), switches.wifiDebugging) {
        context.broadcasts(AdbControl.ACTION_STATE, AdbControl.ACTION_PAIRED).onStart { emit(android.content.Intent()) }.collect {
            value = Wireless(adb.port(), adb.pairedComputers())
        }
    }
    var forgetting by remember { mutableStateOf<PairedComputer?>(null) }
    var asked by remember { mutableStateOf("") }
    val onWifi = wifi.connection.available && wifi.link != null
    SettingsList(stringResource(R.string.title_wireless_debugging)) { spec ->
        item {
            SwitchRow(
                stringResource(R.string.title_wireless_debugging),
                switches.wifiDebugging,
                { app.system.setWifiDebugging(it) },
                spec,
                value = if (onWifi) null else stringResource(R.string.value_needs_wifi),
                enabled = onWifi && adb.wifiSupported,
                labelLines = 2,
            )
        }
        if (switches.wifiDebugging && onWifi) {
            val port = wireless.port
            if (wifi.ip != null && port != null) {
                item { NavRow(stringResource(R.string.label_address_port), spec, onClick = {}, value = "${wifi.ip}:$port") }
            }
            item { NavRow(stringResource(R.string.button_pair_code), spec, onClick = { go(Route.WirelessPair) }, icon = R.drawable.ic_pin) }
            items(wireless.computers, key = { it.guid }) { computer ->
                NavRow(computer.name, spec, onClick = {
                    asked = computer.name
                    forgetting = computer
                }, value = stringResource(R.string.label_paired_m))
            }
        }
    }
    AlertDialog(
        visible = forgetting != null,
        onDismissRequest = { forgetting = null },
        title = { Text(stringResource(R.string.dialog_forget_title, asked), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    forgetting?.let { adb.forget(it.guid) }
                    forgetting = null
                },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { forgetting = null }) },
    )
}

/**
 * Pairing by code (SPEC §3.10): the code in `numeralMedium` with the address and port `adb pair` asks for; "Anuluj" stops it; paired: "Sparowano" and back.
 */
@Composable
fun WirelessPairScreen(app: SettingsApplication, onDone: () -> Unit) {
    val context = LocalContext.current
    val wifi by app.wifi.state.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf<String?>(null) }
    var port by remember { mutableStateOf<Int?>(null) }
    var paired by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { if (!paired) app.adb.stopPairing() }
    }
    // The code is good while it shows: the screen stays on for typing it at the computer, and leaving (the crown) ends the pairing at once, as AOSP's does (review)
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!paired) {
            app.adb.stopPairing()
            onDone()
        }
    }
    LaunchedEffect(Unit) {
        // Pairing starts once the receiver is there: its code can't come before it (review)
        context.broadcasts(AdbControl.ACTION_PAIRING_RESULT, registered = app.adb::startPairing).collect { intent ->
            when (intent.getIntExtra(AdbControl.EXTRA_STATUS, -1)) {
                AdbControl.STATUS_PAIRING_CODE -> {
                    code = intent.getStringExtra(AdbControl.EXTRA_CODE)
                    port = intent.getIntExtra(AdbControl.EXTRA_PORT, -1).takeIf { it > 0 }
                }
                AdbControl.STATUS_SUCCESS -> paired = true
                AdbControl.STATUS_FAIL, AdbControl.STATUS_CANCELLED -> onDone()
            }
        }
    }
    SettingsList(
        title = stringResource(R.string.label_pairing_code),
        edgeButton = {
            EdgeButton(onClick = onDone, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.button_cancel)) }
        },
    ) { spec ->
        item {
            Column(Modifier.fillMaxWidth().transformedHeight(this, spec), horizontalAlignment = Alignment.CenterHorizontally) {
                code?.let { Text(it.chunked(3).joinToString(" "), style = MaterialTheme.typography.numeralMedium) }
                if (wifi.ip != null && port != null) Text("${wifi.ip}:$port", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    SuccessPopup(paired, stringResource(R.string.msg_paired), onDone)
}
