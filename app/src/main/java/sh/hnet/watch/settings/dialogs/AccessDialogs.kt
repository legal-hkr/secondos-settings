package sh.hnet.watch.settings.dialogs

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.NetworkRequestListener
import sh.hnet.watch.settings.system.NetworkRequestSession
import sh.hnet.watch.settings.system.ScannedNetwork
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SettingsTheme
import sh.hnet.watch.settings.ui.StaticLine

/**
 * "Działanie w tle bez ograniczeń?" (SPEC §3.12, S20): an app's `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` for its own `package:`. As AOSP's `RequestIgnoreBatteryOptimizations`, it finishes without asking when the app is already exempt, unknown, or doesn't declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; Allow exempts it and answers `RESULT_OK`. Its own activity, not single-task: the app waits for the result.
 */
class BatteryExemptionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        val packageName = intent.data?.takeIf { it.scheme == "package" }?.schemeSpecificPart
        val power = getSystemService(PowerManager::class.java)
        if (packageName == null || power.isIgnoringBatteryOptimizations(packageName) || !declares(packageName)) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val label = app.platform.appLabel(packageName)
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    icon = { Icon(painterResource(R.drawable.ic_battery_full), contentDescription = null) },
                    title = { Text(stringResource(R.string.dialog_battery_title), textAlign = TextAlign.Center) },
                    text = { Text(stringResource(R.string.dialog_battery_text, label), textAlign = TextAlign.Center) },
                    confirmButton = {
                        AlertDialogDefaults.ConfirmButton(onClick = {
                            app.access.setUnoptimized(packageName, true)
                            setResult(RESULT_OK)
                            finish()
                        })
                    },
                    dismissButton = {
                        AlertDialogDefaults.DismissButton(onClick = {
                            setResult(RESULT_CANCELED)
                            finish()
                        })
                    },
                )
            }
        }
    }

    private fun declares(packageName: String): Boolean = try {
        packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) == true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/**
 * An app asks for a particular Wi-Fi network (`WifiNetworkSpecifier`): Android starts AOSP Settings' action `com.android.settings.wifi.action.NETWORK_REQUEST` and waits for the user's choice among the matching networks (LOGIKA-3 §8: with nothing answering it, Android's Wi-Fi service would fail). The networks come from Android; a tap chooses, a swipe refuses; the outcome shows, then the screen closes.
 */
class NetworkRequestActivity : ComponentActivity(), NetworkRequestListener {
    private var networks by mutableStateOf<List<ScannedNetwork>?>(null)
    private var failed by mutableStateOf(false)
    private var choosing by mutableStateOf(false)
    private lateinit var request: NetworkRequestSession
    private val control get() = (application as SettingsApplication).wifi.control

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appName = intent.getStringExtra(EXTRA_APP_NAME).orEmpty()
        request = control.followNetworkRequest(this, mainExecutor)
        (application as SettingsApplication).platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                AppScaffold {
                    SwipeToDismissBox(onDismissed = ::refuse) { isBackground ->
                        if (!isBackground) {
                            val found = networks
                            SettingsList(stringResource(R.string.title_network_request, appName)) { spec ->
                                when {
                                    found == null -> item { StaticLine(stringResource(R.string.label_scanning), spec) }
                                    found.isEmpty() -> item { StaticLine(stringResource(R.string.msg_network_not_found), spec) }
                                    else -> items(found, key = { it.ssid }) { network ->
                                        NavRow(network.ssid, spec, onClick = { choose(network) }, icon = R.drawable.ic_wifi, enabled = !choosing, labelLines = 2)
                                    }
                                }
                            }
                        }
                    }
                }
                LaunchedEffect(Unit) {
                    // No match within this: Android keeps scanning, the screen says nothing was found
                    delay(SCAN_MS)
                    if (networks == null) networks = emptyList()
                }
                FailurePopup(failed, stringResource(R.string.label_not_connected), onDismiss = ::finish)
            }
        }
    }

    private fun choose(network: ScannedNetwork) {
        choosing = request.select(network)
    }

    private fun refuse() {
        request.reject()
        finish()
    }

    override fun onMatches(networks: List<ScannedNetwork>) {
        if (networks.isNotEmpty()) this.networks = networks
    }

    override fun onAbort() = finish()

    override fun onConnected(success: Boolean) {
        choosing = false
        if (success) finish() else failed = true
    }

    override fun onDestroy() {
        request.stop()
        super.onDestroy()
    }

    private companion object {
        /** AOSP's extras of the action (`NetworkRequestDialogActivity`). */
        const val EXTRA_APP_NAME = "com.android.settings.wifi.extra.APP_NAME"
        const val SCAN_MS = 30_000L
    }
}
