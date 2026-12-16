package sh.hnet.watch.settings.wifi

import android.net.Network
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.ButtonDefaults
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.RevealState
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwipeToReveal
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import java.text.Collator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.ui.EditableRow
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SuccessPopup
import sh.hnet.watch.settings.ui.SwitchRow
import sh.hnet.watch.settings.ui.swipeRow
import sh.hnet.watch.settings.ui.switchValue
import sh.hnet.watch.settings.ui.TextEntrySpec
import sh.hnet.watch.settings.ui.TextEntryState

/** The Wi-Fi list (SPEC §3.2.1): the switch, the networks, "Dodaj sieć", "Zapisane sieci". Scans on entering and every 10 s while on screen. */
@Composable
fun WifiScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                app.wifi.scan()
                delay(SCAN_EVERY_MS)
            }
        }
    }
    val entries = state.entries()
    SettingsList(stringResource(R.string.title_wifi)) { spec ->
        item {
            SwitchRow(stringResource(R.string.title_wifi), state.switch.on, app.wifi::setEnabled, spec, value = switchValue(state.switch, R.string.state_on_n, R.string.state_off_n), enabled = !state.switch.busy)
        }
        if (state.enabled) {
            items(entries, key = { it.key }) { entry ->
                NetworkRow(app, entry, state.network, spec, go)
            }
            if (state.scanning) {
                item { StaticLine(stringResource(R.string.label_scanning), spec) }
            } else if (entries.isEmpty()) {
                item { StaticLine(stringResource(R.string.msg_no_networks), spec) }
            }
            item { NavRow(stringResource(R.string.title_add_network), spec, onClick = { go(Route.WifiAdd) }, icon = R.drawable.ic_add) }
            item { NavRow(stringResource(R.string.title_saved_networks), spec, onClick = { go(Route.WifiSaved) }, value = state.saved.size.toString(), icon = R.drawable.ic_bookmark) }
        }
    }
}

/** A network's row (SPEC §3.2.1): its signal, its name with a lock when a password is needed, its state; a tap does what the state calls for. */
@Composable
private fun TransformingLazyColumnItemScope.NetworkRow(
    app: SettingsApplication,
    entry: WifiEntry,
    network: Network?,
    spec: TransformationSpec,
    go: (Route) -> Unit,
) {
    val onClick: () -> Unit = {
        when (entry.status) {
            WifiStatus.CONNECTED, WifiStatus.NO_INTERNET, WifiStatus.CONNECTING -> go(Route.WifiDetails(entry.ssid, entry.security))
            WifiStatus.SIGN_IN -> network?.let(app.wifi.control::openSignIn)
            WifiStatus.SAVED, WifiStatus.OUT_OF_RANGE -> entry.savedId?.let { app.wifi.control.connect(it) {} }
            WifiStatus.WRONG_PASSWORD -> go(Route.WifiConnect(entry.ssid, entry.security))
            WifiStatus.NEW -> if (entry.security.needsPassword) go(Route.WifiConnect(entry.ssid, entry.security)) else app.wifi.control.connect(entry.ssid, entry.security, null, false) {}
            WifiStatus.UNSUPPORTED -> Unit
        }
    }
    NavRow(
        label = entry.ssid,
        spec = spec,
        onClick = onClick,
        value = statusText(entry.status),
        icon = signalIcon(entry.signal),
        iconTint = if (entry.status == WifiStatus.CONNECTED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        enabled = entry.status != WifiStatus.UNSUPPORTED,
        label2 = if (entry.security.needsPassword && entry.savedId == null) {
            { Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp)) }
        } else {
            null
        },
    )
}

@Composable
private fun statusText(status: WifiStatus): String? = when (status) {
    WifiStatus.CONNECTED -> stringResource(R.string.label_connected)
    WifiStatus.NO_INTERNET -> stringResource(R.string.label_no_internet)
    WifiStatus.SIGN_IN -> stringResource(R.string.label_login_required)
    WifiStatus.CONNECTING -> stringResource(R.string.label_connecting)
    WifiStatus.SAVED -> stringResource(R.string.label_saved)
    WifiStatus.WRONG_PASSWORD -> stringResource(R.string.error_wrong_password)
    WifiStatus.UNSUPPORTED -> stringResource(R.string.label_unsupported)
    WifiStatus.OUT_OF_RANGE -> stringResource(R.string.label_out_of_range)
    WifiStatus.NEW -> null
}

/** The signal's icon (SPEC §3.2.1): full, three, two or one bar; out of range the plain one. */
@DrawableRes
private fun signalIcon(signal: Int?): Int = when (signal) {
    null, 3 -> R.drawable.ic_wifi
    2 -> R.drawable.ic_network_wifi_3_bar
    1 -> R.drawable.ic_network_wifi_2_bar
    else -> R.drawable.ic_network_wifi_1_bar
}

/** The password field of SPEC §2.3: T9 by the keyboard's own rule for passwords, Go connects. */
private fun passwordSpec(hint: String) = TextEntrySpec(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_GO, hint)

/**
 * Connecting with a password (SPEC §3.2.2): the keyboard comes up at once; Go connects. Back shows the network's screen: the password row, the state, "Połącz". Saved passwords are never shown back.
 */
@Composable
fun WifiConnectScreen(app: SettingsApplication, ssid: String, security: WifiSecurity, onConnected: () -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    val attempt = rememberConnectAttempt(app, ssid)
    val entry = remember { TextEntryState() }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<PasswordProblem?>(null) }
    fun connect() {
        problem = passwordProblem(security, password)
        if (problem == null && state.enabled) attempt.start(security, password, hidden = false)
    }
    LaunchedEffect(Unit) {
        // After the first frame: the row is there to take the keyboard
        withFrameNanos {}
        entry.open("")
    }
    val hint = stringResource(R.string.hint_password)
    SettingsList(
        title = ssid,
        edgeButton = {
            EdgeButton(onClick = ::connect, enabled = password.isNotEmpty() && attempt.phase != AttemptPhase.CONNECTING && state.enabled) {
                Text(stringResource(R.string.button_connect))
            }
        },
    ) { spec ->
        item {
            EditableRow(
                label = stringResource(R.string.label_password),
                value = passwordValue(password, problem, attempt.phase == AttemptPhase.WRONG_PASSWORD),
                valueColor = MaterialTheme.colorScheme.error.takeIf { problem != null || attempt.phase == AttemptPhase.WRONG_PASSWORD },
                entry = entry,
                entrySpec = passwordSpec(hint),
                // A tap after a wrong password starts empty (SPEC §3.2.2)
                initial = "",
                onAction = {
                    password = it
                    if (attempt.phase == AttemptPhase.WRONG_PASSWORD) attempt.phase = AttemptPhase.IDLE
                    connect()
                },
                spec = spec,
            )
        }
        attemptLine(attempt.phase)?.let { line -> item { StaticLine(stringResource(line), spec) } }
    }
    SuccessPopup(attempt.phase == AttemptPhase.CONNECTED, stringResource(R.string.label_connected), onConnected)
}

/** The password row's value (SPEC §2.3, §3.2.2): eight dots once there is one (never its length), "Brak" before, the problem in `error`. */
@Composable
private fun passwordValue(password: String, problem: PasswordProblem?, wrong: Boolean): String = when {
    wrong -> stringResource(R.string.error_wrong_password)
    problem == PasswordProblem.SHORT -> stringResource(R.string.error_password_short)
    problem == PasswordProblem.LONG -> stringResource(R.string.error_password_long)
    password.isEmpty() -> stringResource(R.string.value_none)
    else -> DOTS
}

@StringRes
private fun attemptLine(phase: AttemptPhase): Int? = when (phase) {
    AttemptPhase.CONNECTING -> R.string.label_connecting
    AttemptPhase.FAILED -> R.string.label_not_connected
    else -> null
}

/**
 * Adding a hidden network (SPEC §3.2.5): its name (Next goes on to the password), its security, its password when it needs one; "Zapisz" saves it hidden and connects, then as §3.2.2.
 */
@Composable
fun AddNetworkScreen(app: SettingsApplication, security: WifiSecurity, onSecurity: () -> Unit, onConnected: () -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<PasswordProblem?>(null) }
    val nameEntry = remember { TextEntryState() }
    val passwordEntry = remember { TextEntryState() }
    val attempt = rememberConnectAttempt(app, name)
    val nameValid = name.isNotEmpty() && name.toByteArray().size <= MAX_SSID_BYTES
    val passwordValid = !security.needsPassword || passwordProblem(security, password) == null
    fun save() {
        if (security.needsPassword) problem = passwordProblem(security, password)
        if (nameValid && problem == null && state.enabled) attempt.start(security, password.takeIf { security.needsPassword }, hidden = true)
    }
    val nameHint = stringResource(R.string.hint_network_name)
    val passwordHint = stringResource(R.string.hint_password)
    SettingsList(
        title = stringResource(R.string.title_add_network),
        edgeButton = {
            EdgeButton(onClick = ::save, enabled = nameValid && passwordValid && attempt.phase != AttemptPhase.CONNECTING && state.enabled) {
                Text(stringResource(R.string.button_save))
            }
        },
    ) { spec ->
        item {
            EditableRow(
                label = stringResource(R.string.label_network_name),
                value = name.ifEmpty { stringResource(R.string.value_none) },
                entry = nameEntry,
                entrySpec = TextEntrySpec(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT, nameHint),
                initial = name,
                onAction = {
                    name = it.trim()
                    if (security.needsPassword) passwordEntry.open("")
                },
                spec = spec,
            )
        }
        item { NavRow(stringResource(R.string.label_security), spec, onClick = onSecurity, value = stringResource(securityName(security))) }
        if (security.needsPassword) {
            item {
                EditableRow(
                    label = stringResource(R.string.label_password),
                    value = passwordValue(password, problem, attempt.phase == AttemptPhase.WRONG_PASSWORD),
                    valueColor = MaterialTheme.colorScheme.error.takeIf { problem != null || attempt.phase == AttemptPhase.WRONG_PASSWORD },
                    entry = passwordEntry,
                    entrySpec = passwordSpec(passwordHint),
                    initial = "",
                    onAction = {
                        password = it
                        if (attempt.phase == AttemptPhase.WRONG_PASSWORD) attempt.phase = AttemptPhase.IDLE
                        save()
                    },
                    spec = spec,
                )
            }
        }
        attemptLine(attempt.phase)?.let { line -> item { StaticLine(stringResource(line), spec) } }
    }
    SuccessPopup(attempt.phase == AttemptPhase.CONNECTED, stringResource(R.string.label_connected), onConnected)
}

/** The security picker of a hidden network (SPEC §3.2.5); enterprise isn't offered (SPEC §12). */
@Composable
fun SecurityPickerScreen(current: WifiSecurity, onChoose: (WifiSecurity) -> Unit) {
    SettingsList(stringResource(R.string.label_security)) { spec ->
        items(listOf(WifiSecurity.OPEN, WifiSecurity.OWE, WifiSecurity.PSK, WifiSecurity.SAE)) { security ->
            RadioButton(
                selected = security == current,
                onSelect = { onChoose(security) },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                secondaryLabel = if (security.needsPassword) {
                    { Text(stringResource(R.string.label_personal)) }
                } else {
                    null
                },
                label = { Text(stringResource(securityName(security))) },
            )
        }
    }
}

@StringRes
private fun securityName(security: WifiSecurity): Int = when (security) {
    WifiSecurity.OPEN -> R.string.security_none
    WifiSecurity.OWE -> R.string.security_owe
    WifiSecurity.SAE -> R.string.security_wpa3
    else -> R.string.security_wpa2_wpa3
}

/**
 * A network's details (SPEC §3.2.6): its state, signal, band and speed, address, MAC choice and automatic joining (each only when known); "Zapomnij" goes back to the list, where the row waits 5 s with "Cofnij".
 */
@Composable
fun WifiDetailsScreen(app: SettingsApplication, ssid: String, security: WifiSecurity, onMac: () -> Unit, onForgotten: () -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    val entry = state.entries(withOutOfRange = true).firstOrNull { it.ssid == ssid && it.security == security }
    val saved = state.saved.firstOrNull { it.ssid == ssid && it.security == security }
    val link = state.link?.takeIf { entry?.status in setOf(WifiStatus.CONNECTED, WifiStatus.NO_INTERNET, WifiStatus.SIGN_IN) }
    var asking by remember { mutableStateOf(false) }
    SettingsList(
        title = ssid,
        edgeButton = {
            if (saved != null) {
                EdgeButton(onClick = { asking = true }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.button_forget)) }
            }
        },
    ) { spec ->
        entry?.let { e -> item { statusText(e.status)?.let { StaticLine(it, spec) } } }
        val signal = link?.signal ?: entry?.signal
        if (signal != null) item { NavRow(stringResource(R.string.label_signal), spec, onClick = {}, value = stringResource(signalName(signal))) }
        if (link != null) {
            bandOf(link.frequency)?.let { band ->
                item { NavRow(stringResource(R.string.label_band), spec, onClick = {}, value = stringResource(R.string.value_band_speed, stringResource(bandName(band)), link.linkSpeed)) }
            }
            state.ip?.let { ip -> item { NavRow(stringResource(R.string.label_ip), spec, onClick = {}, value = ip) } }
        }
        if (saved != null) {
            item { NavRow(stringResource(R.string.label_mac), spec, onClick = onMac, value = stringResource(if (saved.randomMac) R.string.value_mac_random else R.string.value_mac_device)) }
            item { SwitchRow(stringResource(R.string.label_auto_connect), saved.autoJoin, { app.wifi.control.setAutoJoin(saved.id, it) }, spec, labelLines = 2) }
        }
    }
    ForgetNetworkDialog(visible = asking && saved != null, ssid = ssid, security = security, onDismiss = { asking = false }) {
        saved?.let { app.wifi.forget(it.id) }
        asking = false
        onForgotten()
    }
}

/**
 * "Zapomnieć …?" (owner, 16 Dec 2026: on the watch every removal asks first, no Undo): the network's name, what forgetting costs, the confirm in the error colors (SPEC §2, 8).
 */
@Composable
private fun ForgetNetworkDialog(visible: Boolean, ssid: String, security: WifiSecurity, onDismiss: () -> Unit, onForget: () -> Unit) {
    // The name the question shows, kept while it fades out
    var shown by remember { mutableStateOf(ssid) }
    if (visible) shown = ssid
    AlertDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.dialog_forget_title, shown), textAlign = TextAlign.Center) },
        text = if (security.needsPassword) {
            { Text(stringResource(R.string.dialog_forget_network_text), textAlign = TextAlign.Center) }
        } else {
            null
        },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = onForget,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = onDismiss) },
    )
}

@StringRes
private fun signalName(signal: Int): Int = when (signal) {
    3 -> R.string.signal_excellent
    2 -> R.string.signal_good
    1 -> R.string.signal_fair
    else -> R.string.signal_weak
}

@StringRes
private fun bandName(band: Band): Int = when (band) {
    Band.GHZ_2_4 -> R.string.value_band_24
    Band.GHZ_5 -> R.string.value_band_5
    Band.GHZ_6 -> R.string.value_band_6
}

/** The MAC address a network sees (SPEC §3.2.6): random (Android 11's default) or the device's, shown so it can go into a router's list; the choice joins the network again. */
@Composable
fun WifiMacScreen(app: SettingsApplication, ssid: String, security: WifiSecurity, onDone: () -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    val saved = state.saved.firstOrNull { it.ssid == ssid && it.security == security }
    val deviceMac = remember { app.wifi.control.deviceMac() }
    SettingsList(stringResource(R.string.label_mac)) { spec ->
        if (saved == null) return@SettingsList
        listOf(true, false).forEach { random ->
            item {
                RadioButton(
                    selected = saved.randomMac == random,
                    onSelect = {
                        if (saved.randomMac != random) app.wifi.control.setRandomMac(saved.id, random) {}
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    secondaryLabel = (if (random) stringResource(R.string.value_mac_random_desc) else deviceMac)?.let { { Text(it) } },
                    label = { Text(stringResource(if (random) R.string.value_mac_random else R.string.value_mac_device)) },
                )
            }
        }
    }
}

/** The saved networks (SPEC §3.2.6): A–Z, in range or not; a swipe asks to forget (no Undo, owner 16 Dec 2026), a tap opens the details. */
@Composable
fun SavedNetworksScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val state by app.wifi.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val collator = remember(locale) { Collator.getInstance(locale) }
    val entries = state.entries(withOutOfRange = true).filter { it.savedId != null }.sortedWith { a, b -> collator.compare(a.ssid, b.ssid) }
    var asked by remember { mutableStateOf<WifiEntry?>(null) }
    val scope = rememberCoroutineScope()
    val reveals = remember { mutableMapOf<String, RevealState>() }
    fun close() {
        asked?.let { entry -> reveals[entry.key]?.let { scope.launch { it.animateTo(RevealValue.Covered) } } }
        asked = null
    }
    SettingsList(stringResource(R.string.title_saved_networks)) { spec ->
        if (entries.isEmpty()) {
            item { StaticLine(stringResource(R.string.msg_no_saved_networks), spec) }
        }
        items(entries, key = { it.key }) { entry ->
            val reveal = rememberRevealState()
            reveals[entry.key] = reveal
            SwipeToReveal(
                revealState = reveal,
                modifier = Modifier.swipeRow(this, spec),
                primaryAction = {
                    PrimaryActionButton(
                        onClick = { asked = entry },
                        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                        text = { Text(stringResource(R.string.button_forget)) },
                    )
                },
                onSwipePrimaryAction = { asked = entry },
            ) {
                NavRow(
                    label = entry.ssid,
                    spec = spec,
                    onClick = { go(Route.WifiDetails(entry.ssid, entry.security)) },
                    value = statusText(entry.status),
                    transformed = false,
                )
            }
        }
    }
    val current = asked
    ForgetNetworkDialog(visible = current != null, ssid = current?.ssid.orEmpty(), security = current?.security ?: WifiSecurity.OPEN, onDismiss = ::close) {
        current?.savedId?.let(app.wifi::forget)
        asked = null
    }
}

private const val DOTS = "••••••••"
private const val SCAN_EVERY_MS = 10_000L
private const val MAX_SSID_BYTES = 32
