package sh.hnet.watch.settings.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.openKeyboardOptions
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SwitchRow
import sh.hnet.watch.settings.wifi.WifiStatus

/**
 * The main list (SPEC §3.1), with stage 1's rows (LOGIKA §11): Wi-Fi, Bluetooth, airplane mode, the keyboard, About, and developer options while they are on. "Ekran główny" comes with the launcher's options.
 */
@Composable
fun MainScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val context = LocalContext.current
    val wifi by app.wifi.state.collectAsStateWithLifecycle()
    val bluetooth by app.bluetooth.state.collectAsStateWithLifecycle()
    val switches by app.system.switches.collectAsStateWithLifecycle()
    var cantOpen by remember { mutableStateOf(false) }
    val version = remember { app.platform.property("ro.secondos.version") }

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

    SettingsList(stringResource(R.string.app_name)) { spec ->
        item { NavRow(stringResource(R.string.title_wifi), spec, onClick = { go(Route.Wifi) }, value = wifiValue, icon = R.drawable.ic_wifi) }
        item { NavRow(stringResource(R.string.title_bluetooth), spec, onClick = { go(Route.Bluetooth) }, value = bluetoothValue, icon = R.drawable.ic_bluetooth) }
        // No secondary label: the rows above show the radios (SPEC §3.1)
        item { SwitchRow(stringResource(R.string.label_airplane), switches.airplane, { app.platform.setAirplaneMode(it) }, spec, icon = R.drawable.ic_flight, labelLines = 2) }
        item { NavRow(stringResource(R.string.title_keyboard), spec, onClick = { if (!openKeyboardOptions(context)) cantOpen = true }, icon = R.drawable.ic_keyboard) }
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
