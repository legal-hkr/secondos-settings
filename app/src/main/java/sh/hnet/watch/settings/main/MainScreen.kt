package sh.hnet.watch.settings.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.phone.phoneValue
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.battery.batteryIcon
import sh.hnet.watch.settings.battery.batteryLevel
import sh.hnet.watch.settings.display.brightnessState
import sh.hnet.watch.settings.display.brightnessValue
import sh.hnet.watch.settings.location.locationValue
import sh.hnet.watch.settings.openKeyboardOptions
import sh.hnet.watch.settings.openLauncherOptions
import sh.hnet.watch.settings.security.securityValue
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SwitchRow
import sh.hnet.watch.settings.wifi.WifiStatus

/**
 * The main list (SPEC §3.1): the phone, Wi-Fi, Bluetooth, airplane mode, Display, Vibration and notifications, Apps, Battery, Location, Security, the launcher's options ("Ekran główny"), the keyboard, System, About, and developer options while they are on.
 */
@Composable
fun MainScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val context = LocalContext.current
    val wifi by app.wifi.state.collectAsStateWithLifecycle()
    val bluetooth by app.bluetooth.state.collectAsStateWithLifecycle()
    val switches by app.system.switches.collectAsStateWithLifecycle()
    var cantOpen by remember { mutableStateOf(false) }
    val version = remember { app.platform.property("ro.secondos.version") }
    val brightness = brightnessState()
    val dndOn by app.zenState.on.collectAsStateWithLifecycle()
    val battery = batteryLevel()
    val percent = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0])

    val wifiValue = when {
        !wifi.enabled -> stringResource(R.string.state_off_n)
        else -> wifi.entries().firstOrNull { it.status == WifiStatus.CONNECTED || it.status == WifiStatus.NO_INTERNET || it.status == WifiStatus.SIGN_IN }?.ssid ?: stringResource(R.string.state_on_n)
    }
    val connected = bluetooth.paired.filter { it.connected }
    val bluetoothValue = when {
        !bluetooth.enabled -> stringResource(R.string.state_off_m)
        connected.size == 1 -> connected.single().item.name
        connected.size > 1 -> stringResource(R.string.value_connected_count, connected.size)
        else -> stringResource(R.string.state_on_m)
    }

    val phone by app.phone.state.collectAsStateWithLifecycle()

    SettingsList(stringResource(R.string.app_name)) { spec ->
        // The phone first (S23); not in an image without the bridge
        if (phone.available) item { NavRow(stringResource(R.string.title_phone), spec, onClick = { go(Route.Phone) }, value = phoneValue(phone), icon = R.drawable.ic_mobile) }
        item { NavRow(stringResource(R.string.title_wifi), spec, onClick = { go(Route.Wifi) }, value = wifiValue, icon = R.drawable.ic_wifi) }
        item { NavRow(stringResource(R.string.title_bluetooth), spec, onClick = { go(Route.Bluetooth) }, value = bluetoothValue, icon = R.drawable.ic_bluetooth) }
        // No secondary label: the rows above show the radios (SPEC §3.1)
        item { SwitchRow(stringResource(R.string.label_airplane), switches.airplane, { app.platform.setAirplaneMode(it) }, spec, icon = R.drawable.ic_flight, labelLines = 2) }
        item { NavRow(stringResource(R.string.title_display), spec, onClick = { go(Route.Display) }, value = stringResource(R.string.value_brightness, brightnessValue(brightness)), icon = R.drawable.ic_brightness_medium) }
        item {
            NavRow(
                stringResource(R.string.title_vibration_notifications),
                spec,
                onClick = { go(Route.Vibration) },
                value = if (dndOn) stringResource(R.string.value_dnd_on) else null,
                icon = R.drawable.ic_mobile_vibrate,
                labelLines = 2,
            )
        }
        item { NavRow(stringResource(R.string.title_apps), spec, onClick = { go(Route.Apps) }, icon = R.drawable.ic_apps) }
        item {
            NavRow(
                stringResource(R.string.title_battery),
                spec,
                onClick = { go(Route.Battery) },
                value = battery?.let { if (it.charging) stringResource(R.string.value_charging_level, it.percent) else percent.format(it.percent / 100.0) },
                icon = battery?.let(::batteryIcon) ?: R.drawable.ic_battery_5_bar,
            )
        }
        item { NavRow(stringResource(R.string.title_location), spec, onClick = { go(Route.Location) }, value = locationValue(app), icon = R.drawable.ic_location_on) }
        item { NavRow(stringResource(R.string.title_security), spec, onClick = { go(Route.Security) }, value = securityValue(app), icon = R.drawable.ic_lock) }
        item { NavRow(stringResource(R.string.title_launcher), spec, onClick = { if (!openLauncherOptions(context)) cantOpen = true }, icon = R.drawable.ic_watch) }
        item { NavRow(stringResource(R.string.title_keyboard), spec, onClick = { if (!openKeyboardOptions(context)) cantOpen = true }, icon = R.drawable.ic_keyboard) }
        item { NavRow(stringResource(R.string.title_system), spec, onClick = { go(Route.System) }, icon = R.drawable.ic_settings) }
        item {
            NavRow(
                stringResource(R.string.title_about),
                spec,
                onClick = { go(Route.About) },
                value = version.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.value_secondos, it) },
                icon = R.drawable.ic_info,
            )
        }
        if (switches.developer) {
            item { NavRow(stringResource(R.string.title_developer), spec, onClick = { go(Route.Developer) }, icon = R.drawable.ic_code, labelLines = 2) }
        }
    }
    FailurePopup(cantOpen, stringResource(R.string.msg_cant_open), generic = true) { cantOpen = false }
}
