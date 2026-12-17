package sh.hnet.watch.settings.about

import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import kotlin.math.roundToLong
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.bluetooth.cleanName
import sh.hnet.watch.settings.security.PinFlowMessages
import sh.hnet.watch.settings.security.PinTask
import sh.hnet.watch.settings.security.pinFlow
import sh.hnet.watch.settings.security.rememberPinFlow
import sh.hnet.watch.settings.ui.EditableRow
import sh.hnet.watch.settings.ui.IconPopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.TextEntrySpec
import sh.hnet.watch.settings.ui.TextEntryState

/**
 * Seven taps on the build number, each within 3 s of the one before, turn developer options on (SPEC §3.9, Android's gesture); no countdown.
 */
class BuildTaps(private val needed: Int = 7, private val withinMs: Long = 3_000) {
    private var count = 0
    private var last = Long.MIN_VALUE

    /** A tap at [now]: true on the one that completes the gesture. */
    fun tap(now: Long): Boolean {
        count = if (last != Long.MIN_VALUE && now - last <= withinMs) count + 1 else 1
        last = now
        if (count < needed) return false
        count = 0
        last = Long.MIN_VALUE
        return true
    }
}

/** "3 dni, 4 godz.", "4 godz.", "12 min" (SPEC §3.9). */
@Composable
private fun uptimeText(millis: Long): String {
    val minutes = millis / 60_000
    val days = (minutes / (60 * 24)).toInt()
    val hours = ((minutes / 60) % 24).toInt()
    return when {
        days > 0 -> stringResource(R.string.value_join, pluralStringResource(R.plurals.value_days, days, days), stringResource(R.string.value_hours, hours))
        hours > 0 -> stringResource(R.string.value_hours, hours)
        else -> stringResource(R.string.value_minutes, minutes.toInt())
    }
}

/**
 * About (SPEC §3.9): the watch's name (the Bluetooth name), model, versions, build number with the developer gesture, serial number and addresses (only here and in a network's details, SPEC §2, 13), uptime, storage, licenses.
 */
@Composable
fun AboutScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val bluetooth by app.bluetooth.state.collectAsStateWithLifecycle()
    val wifi by app.wifi.state.collectAsStateWithLifecycle()
    val switches by app.system.switches.collectAsStateWithLifecycle()
    val nameEntry = remember { TextEntryState() }
    val taps = remember { BuildTaps() }
    var developerOn by remember { mutableStateOf(false) }
    val lock by app.security.state.collectAsStateWithLifecycle()
    val pin = rememberPinFlow(app)
    val pinHint = stringResource(pin.step.hint)
    val version = remember { app.platform.property("ro.secondos.version") }
    val serial = remember { app.platform.serial() }
    val wifiMac = remember { app.wifi.control.deviceMac() }
    val btAddress = remember { app.bluetooth.control.address }
    val storage = remember { app.platform.storageTotal() }
    val locale = LocalConfiguration.current.locales[0]
    val hint = stringResource(R.string.label_watch_name)
    // Android's device name, set with Bluetooth's (Bluetooth's alone when it was named elsewhere)
    val watchName = switches.deviceName.ifEmpty { bluetooth.name }
    SettingsList(stringResource(R.string.title_about)) { spec ->
        item {
            EditableRow(
                label = stringResource(R.string.label_watch_name),
                value = watchName,
                entry = nameEntry,
                entrySpec = TextEntrySpec(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_DONE, hint),
                initial = watchName,
                onAction = { typed -> cleanName(typed)?.let(app.bluetooth::setName) },
                spec = spec,
            )
        }
        // The watch's own values (secondos_bluefish.mk): no names written into the app
        item { NavRow(stringResource(R.string.label_model), spec, onClick = {}, value = "${Build.MANUFACTURER} ${Build.MODEL}") }
        if (version.isNotEmpty()) item { NavRow(stringResource(R.string.label_secondos), spec, onClick = {}, value = version) }
        item { NavRow(stringResource(R.string.label_android), spec, onClick = {}, value = stringResource(R.string.value_android, Build.VERSION.RELEASE, Build.VERSION.SECURITY_PATCH)) }
        item {
            // With a PIN, the PIN before developer options go on (SPEC §3.9, §3.11): the row hosts its keyboard
            NavRow(stringResource(R.string.label_build), spec, onClick = {
                if (!switches.developer && !pin.busy && taps.tap(SystemClock.uptimeMillis())) {
                    val enable = {
                        app.system.setDeveloper(true)
                        developerOn = true
                    }
                    if (lock.secure) pin.start(PinTask.CONFIRM, enable) else enable()
                }
            }, modifier = Modifier.pinFlow(pin, pinHint), value = Build.ID)
        }
        serial?.let { item { NavRow(stringResource(R.string.label_serial), spec, onClick = {}, value = it) } }
        wifiMac?.let { item { NavRow(stringResource(R.string.label_wifi_mac), spec, onClick = {}, value = it) } }
        btAddress?.let { item { NavRow(stringResource(R.string.label_bt_address), spec, onClick = {}, value = it) } }
        wifi.ip?.let { item { NavRow(stringResource(R.string.label_ip), spec, onClick = {}, value = it) } }
        item { NavRow(stringResource(R.string.label_uptime), spec, onClick = {}, value = uptimeText(SystemClock.elapsedRealtime())) }
        item { NavRow(stringResource(R.string.label_storage), spec, onClick = {}, value = gigabytes(storage, locale)) }
        item { NavRow(stringResource(R.string.title_licenses), spec, onClick = { go(Route.Licenses) }, icon = R.drawable.ic_gavel) }
    }
    IconPopup(developerOn, stringResource(R.string.msg_developer_on), R.drawable.ic_code) { developerOn = false }
    PinFlowMessages(pin)
}

/** Storage as the box says it: whole gigabytes, "8 GB". */
private fun gigabytes(bytes: Long, locale: java.util.Locale): String = NumberFormat.getIntegerInstance(locale).format((bytes / 1e9).roundToLong()) + " GB"
