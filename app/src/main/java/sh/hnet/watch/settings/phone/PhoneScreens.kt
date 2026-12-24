package sh.hnet.watch.settings.phone

import androidx.activity.compose.LocalActivity
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.IconPopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow

/** The main list's row value (watch SPEC §3.1): "Niesparowany", "Pixel 8, połączono" or "Telefon – brak połączenia". */
@Composable
fun phoneValue(state: PhoneState): String = when {
    !state.paired -> stringResource(R.string.phone_none)
    state.connected -> stringResource(R.string.phone_state_connected, state.name.orEmpty())
    else -> stringResource(R.string.phone_not_connected_title)
}

/** The phone page (watch SPEC §3.3, S23 revised): the empty state, the phone's states, "Zapomnij". */
@Composable
fun PhoneScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val state by app.phone.state.collectAsStateWithLifecycle()
    var forgetting by rememberSaveable { mutableStateOf(false) }
    when {
        !state.paired -> EmptyState(
            icon = if (state.removedOnPhone) R.drawable.ic_link_off else R.drawable.ic_mobile,
            problem = state.removedOnPhone,
            text = stringResource(R.string.phone_none),
            detail = if (state.removedOnPhone) stringResource(R.string.phone_removed_on_phone) else null,
            button = stringResource(R.string.phone_connect),
            onButton = { go(Route.PhonePairing) },
        )
        else -> SettingsList(
            stringResource(R.string.title_phone),
            edgeButton = {
                EdgeButton(onClick = { forgetting = true }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.phone_forget)) }
            },
        ) { spec ->
            when (state.mismatch) {
                LinkContract.MISMATCH_UPDATE_PHONE -> {
                    item { StaticLine(stringResource(R.string.phone_update_app_title), spec, MaterialTheme.colorScheme.error) }
                    item { StaticLine(stringResource(R.string.phone_update_app_text, state.mismatchVersion ?: "?"), spec) }
                }
                LinkContract.MISMATCH_UPDATE_WATCH -> {
                    item { StaticLine(stringResource(R.string.phone_update_watch_title), spec, MaterialTheme.colorScheme.error) }
                    item { StaticLine(stringResource(R.string.phone_update_watch_text, state.mismatchVersion ?: "?"), spec) }
                }
                else -> if (state.connected) {
                    item { StaticLine(stringResource(R.string.phone_state_connected, state.name.orEmpty()), spec) }
                } else {
                    item { StaticLine(stringResource(R.string.phone_not_connected_title), spec) }
                    if (state.lastSeen > 0) item { StaticLine(stringResource(R.string.phone_last_seen, lastSeen(LocalContext.current, state.lastSeen)), spec) }
                }
            }
            // The battery only while connected: away, the value would be stale
            if (state.connected) state.battery?.let { level ->
                item {
                    NavRow(
                        stringResource(R.string.phone_battery),
                        spec,
                        onClick = {},
                        value = if (state.charging) stringResource(R.string.phone_battery_charging, level) else stringResource(R.string.phone_battery_value, level),
                        icon = batteryIcon(level, state.charging),
                    )
                }
            }
            // The watch's own switches (SPEC §3.3)
            item { SwitchRow(stringResource(R.string.phone_notifications), state.notificationsFromPhone, { app.phone.setFlag(LinkContract.FLAG_NOTIFICATIONS, it) }, spec, labelLines = 2) }
            item { SwitchRow(stringResource(R.string.phone_media), state.mediaFromPhone, { app.phone.setFlag(LinkContract.FLAG_MEDIA, it) }, spec, labelLines = 2) }
            item { SwitchRow(stringResource(R.string.phone_time), state.timeFromPhone, { app.phone.setFlag(LinkContract.FLAG_TIME, it) }, spec, labelLines = 2) }
            item { SwitchRow(stringResource(R.string.phone_health), state.healthToPhone, { app.phone.setFlag(LinkContract.FLAG_HEALTH, it) }, spec, labelLines = 2) }
        }
    }
    AskDialog(
        visible = forgetting,
        title = stringResource(R.string.phone_forget_title),
        text = stringResource(R.string.phone_forget_text),
        icon = R.drawable.ic_link_off,
        onDismiss = { forgetting = false },
    ) {
        forgetting = false
        app.phone.forget()
    }
}

/** The family's empty state (SPEC §3.2.1): the symbol in a 52 dp circle, "Telefon", the state, the EdgeButton. */
@Composable
private fun EmptyState(@DrawableRes icon: Int, problem: Boolean, text: String, detail: String?, button: String, onButton: () -> Unit) {
    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list, edgeButton = { EdgeButton(onClick = onButton) { Text(button) } }) { padding ->
        TransformingLazyColumn(state = list, contentPadding = padding) {
            item { EmptyContent(icon, problem, text, detail) }
        }
    }
}

@Composable
private fun EmptyContent(@DrawableRes icon: Int, problem: Boolean, text: String, detail: String?) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = if (problem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(stringResource(R.string.title_phone), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
    }
}

@DrawableRes
private fun batteryIcon(level: Int, charging: Boolean): Int = when {
    charging -> R.drawable.ic_battery_charging_full
    level >= 95 -> R.drawable.ic_battery_full
    level >= 80 -> R.drawable.ic_battery_6_bar
    level >= 65 -> R.drawable.ic_battery_5_bar
    level >= 50 -> R.drawable.ic_battery_4_bar
    level >= 35 -> R.drawable.ic_battery_3_bar
    level >= 20 -> R.drawable.ic_battery_2_bar
    level >= 5 -> R.drawable.ic_battery_1_bar
    else -> R.drawable.ic_battery_0_bar
}

/** "dziś, 8:15", "wczoraj, 21:40", then the date (the phone's format). */
private fun lastSeen(context: Context, time: Long): String {
    val clock = DateFormat.getTimeFormat(context).format(java.util.Date(time))
    return when {
        DateUtils.isToday(time) -> context.getString(R.string.phone_today_at, clock)
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> context.getString(R.string.phone_yesterday_at, clock)
        else -> DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE)
    }
}

/**
 * The pairing screen (watch SPEC §3.2.2): Bluetooth on, the QR code and the nine digits, full brightness and no
 * timeout while they show; "Łączenie…" with the phone's name while the phone sets up; "Połączono z …", then the phone
 * page. A failure shows "Nie połączono" and the next code. Leaving ends pairing.
 *
 * [onWithout]: the first run's phone step (§3.5) – the same screen, with "Bez telefonu" as its last action, reached by
 * scrolling (the code leaves it no room at rest).
 */
@Composable
fun PairingScreen(app: SettingsApplication, onDone: () -> Unit, onWithout: (() -> Unit)? = null) {
    val state by app.phone.state.collectAsStateWithLifecycle()
    val bluetooth by app.bluetooth.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var started by remember { mutableStateOf(false) }
    var showTurningOn by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var lastFailures by remember { mutableStateOf<Int?>(null) }
    var connected by remember { mutableStateOf<String?>(null) }

    // Bluetooth first: opening the screen turns it on (not off again on leaving); "Włączanie Bluetootha…" only after 0.5 s
    LaunchedEffect(bluetooth.enabled) {
        if (!bluetooth.enabled) {
            app.bluetooth.setEnabled(true)
            delay(500)
            showTurningOn = true
        } else {
            started = true
        }
    }
    // Pairing lasts while the screen shows, not once it was left with the crown (review): it ends then, and begins anew on coming back. One under way is left to finish; the bridge ends it by itself when Settings stays quiet
    LaunchedEffect(started, lifecycle) {
        if (!started) return@LaunchedEffect
        var back = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!back || !app.phone.pairingUnderWay()) app.phone.startPairing()
            back = true
            try {
                while (true) {
                    delay(30_000)
                    app.phone.keepPairing()
                }
            } finally {
                if (!app.phone.pairingUnderWay()) app.phone.stopPairing()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { app.phone.stopPairing() } }
    LaunchedEffect(state.pairingFailures) {
        val previous = lastFailures
        if (previous != null && state.pairingFailures > previous) failed = true
        lastFailures = state.pairingFailures
    }
    LaunchedEffect(state.pairing) {
        if (state.pairing == LinkContract.PAIRING_CONNECTED && connected == null) connected = state.name.orEmpty()
    }

    val showing = state.pairing == LinkContract.PAIRING_SHOWING && state.qr != null && state.code != null && bluetooth.enabled
    FullBrightness(showing)

    val connecting = state.pairing == LinkContract.PAIRING_CONNECTING || state.pairing == LinkContract.PAIRING_CONNECTED
    val pages: @Composable () -> Unit = {
        // The code travels with its phase: the outgoing page keeps drawing while it fades, and by then the state has
        // no code any more (owner's test, 17 Dec 2026: an empty QR code crashed Settings on every pairing)
        Crossfade(
            targetState = when {
                !bluetooth.enabled -> PairingView(if (showTurningOn) Phase.TURNING_ON else Phase.NOTHING)
                connecting -> PairingView(Phase.CONNECTING)
                showing -> PairingView(Phase.CODE, state.qr.orEmpty(), state.code.orEmpty())
                else -> PairingView(Phase.NOTHING)
            },
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "pairing",
        ) { view ->
            when (view.phase) {
                Phase.TURNING_ON -> Progress(R.drawable.ic_bluetooth, stringResource(R.string.phone_bluetooth_turning_on), null)
                Phase.CONNECTING -> Progress(null, stringResource(R.string.phone_connecting), state.name)
                Phase.CODE -> PairingCode(view.qr, view.code)
                Phase.NOTHING -> Unit
            }
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (onWithout == null) {
            pages()
        } else {
            // One item as tall as the screen, the code where it always is; the button follows it
            val list = rememberTransformingLazyColumnState()
            val height = LocalConfiguration.current.screenHeightDp.dp
            ScreenScaffold(
                scrollState = list,
                timeText = {},
                edgeButton = {
                    // Not while a phone is connecting: that pairing ends with the phone, not without it
                    EdgeButton(onClick = onWithout, enabled = !connecting, colors = ButtonDefaults.filledTonalButtonColors()) {
                        Text(stringResource(R.string.setup_without_phone))
                    }
                },
            ) { padding ->
                TransformingLazyColumn(state = list, contentPadding = PaddingValues(bottom = padding.calculateBottomPadding())) {
                    item { Box(Modifier.fillMaxWidth().height(height)) { pages() } }
                }
            }
        }
    }
    FailurePopup(failed, stringResource(R.string.phone_not_connected)) { failed = false }
    IconPopup(connected != null, stringResource(R.string.phone_connected_to, connected.orEmpty()), R.drawable.ic_mobile) {
        connected = null
        onDone()
    }
}

private enum class Phase { NOTHING, TURNING_ON, CODE, CONNECTING }

/** What the pairing screen shows: its phase, and for the code page the code itself. */
private data class PairingView(val phase: Phase, val qr: String = "", val code: String = "")

/** Full brightness and no timeout on this window only, while [on] (watch SPEC §3.2.2). */
@Composable
private fun FullBrightness(on: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(on) {
        val window = activity.window
        val attributes = window.attributes
        if (on) {
            attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.attributes = attributes
        onDispose {
            val restore = window.attributes
            restore.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = restore
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@Composable
private fun Progress(@DrawableRes icon: Int?, title: String, detail: String?) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (icon != null) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        } else {
            CircularProgressIndicator(Modifier.size(32.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * The code (watch SPEC §3.2.2, §5.1 `QrCode`): version 5, 37 modules and a quiet zone of 4, at 3 dp (6 px) a module,
 * 135 dp, top at 31 dp; black on white (the scanner's need, not a theme role); the digits in groups of three under
 * it. No `TimeText`, no title.
 */
@Composable
private fun PairingCode(qr: String, code: String) {
    val bitmap = remember(qr) { qrBitmap(qr) }
    val grouped = remember(code) { group(code) }
    val label = stringResource(R.string.phone_pairing_code_qr)
    Box(Modifier.fillMaxSize()) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = label,
            filterQuality = FilterQuality.None,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = 31.dp).size(135.dp),
        )
        Text(
            grouped,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = 169.dp).fillMaxWidth().semantics { contentDescription = code.toCharArray().joinToString(" ") },
        )
    }
}

/** The QR code as a 45 × 45 bitmap, one pixel a module (the quiet zone included). */
private fun qrBitmap(text: String): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4, EncodeHintType.QR_VERSION to 5)
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    val bitmap = createBitmap(matrix.width, matrix.height)
    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
        bitmap[x, y] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return bitmap
}

/** "482 913 075": groups of three, a last group of one joining the one before (as the phone). */
internal fun group(digits: String): String {
    val groups = digits.chunked(3).toMutableList()
    if (groups.size > 1 && groups.last().length == 1) groups[groups.size - 2] += groups.removeAt(groups.size - 1)
    return groups.joinToString(" ")
}
