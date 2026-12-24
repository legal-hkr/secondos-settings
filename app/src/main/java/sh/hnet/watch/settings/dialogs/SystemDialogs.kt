package sh.hnet.watch.settings.dialogs

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.state.broadcasts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import sh.hnet.watch.settings.ui.SettingsTheme

/** An app's name for a system dialog ("Aplikacja: Ćwiczenia"), from the package that asked. */
private fun Activity.callerName(): String? {
    val packageName = callingPackage ?: referrer?.host ?: return null
    return (application as SettingsApplication).platform.appLabel(packageName)
}

/** Waits until Bluetooth is on (at most 10 s): visibility can only be set then (`BluetoothAdapter.setScanMode`), and an app is told "on" only when it is (as AOSP's `RequestPermissionActivity`). */
private suspend fun Activity.bluetoothOn(app: SettingsApplication): Boolean {
    if (app.bluetooth.control.enabled) return true
    return withTimeoutOrNull(BLUETOOTH_ON_MS) {
        broadcasts(BluetoothAdapter.ACTION_STATE_CHANGED).first { it.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON }
        true
    } ?: app.bluetooth.control.enabled
}

private const val BLUETOOTH_ON_MS = 10_000L

/**
 * An app turns Bluetooth on or makes the watch visible (SPEC §3.12): `BluetoothAdapter.ACTION_REQUEST_ENABLE` and `ACTION_REQUEST_DISCOVERABLE`, answered with Android's results (`RESULT_OK`, or the visible time in seconds).
 */
class BluetoothRequestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        val control = app.bluetooth.control
        val discoverable = intent.action == BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE
        if (!control.present || (!discoverable && control.enabled)) {
            setResult(if (control.present) RESULT_OK else RESULT_CANCELED)
            finish()
            return
        }
        val seconds = intent.getIntExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DEFAULT_VISIBLE_S).let { if (it in 1..MAX_VISIBLE_S) it else DEFAULT_VISIBLE_S }
        val caller = callerName()
        app.platform.hideOverlays(window)
        setContent {
            val scope = rememberCoroutineScope()
            SettingsTheme {
                AlertDialog(
                    visible = true,
                    onDismissRequest = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    icon = { Icon(painterResource(R.drawable.ic_bluetooth), contentDescription = null) },
                    title = {
                        Text(
                            if (discoverable) pluralStringResource(R.plurals.dialog_bt_visible, minutes(seconds), minutes(seconds)) else stringResource(R.string.dialog_bt_enable),
                            textAlign = TextAlign.Center,
                        )
                    },
                    text = caller?.let { { Text(stringResource(R.string.value_app, it), textAlign = TextAlign.Center) } },
                    confirmButton = {
                        AlertDialogDefaults.ConfirmButton(onClick = {
                            if (!control.enabled) control.setEnabled(true)
                            scope.launch {
                                val on = bluetoothOn(app)
                                if (on && discoverable) app.bluetooth.makeVisible(seconds)
                                setResult(if (!on) RESULT_CANCELED else if (discoverable) seconds else RESULT_OK)
                                finish()
                            }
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

    private fun minutes(seconds: Int) = (seconds + 59) / 60

    private companion object {
        const val DEFAULT_VISIBLE_S = 120
        const val MAX_VISIBLE_S = 3600
    }
}

/** A stacked system dialog (SPEC §3.12): icon, title, text, the recommended answer filled, the others tonal. */
@Composable
private fun StackedDialog(icon: Int, title: String, text: String?, answers: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    AlertDialog(
        visible = true,
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = text?.let { { Text(it, textAlign = TextAlign.Center) } },
    ) {
        answers.forEachIndexed { index, (label, action) ->
            item {
                Button(
                    onClick = action,
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (index == 0) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    label = { Text(label) },
                )
            }
        }
    }
}

/**
 * "Allow USB debugging?" (SPEC §3.12): the framework opens it through `config_customAdbPublicKeyConfirmationComponent` (SecondOS's overlay) with the computer's `key` and `fingerprints`; the answer goes to `IAdbManager`.
 */
class UsbDebuggingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra("key")
        val fingerprints = intent.getStringExtra("fingerprints").orEmpty()
        val app = application as SettingsApplication
        val adb = app.adb
        if (key == null) {
            finish()
            return
        }
        app.platform.hideOverlays(window)
        var answered = false
        fun answer(block: () -> Unit) {
            answered = true
            block()
            finish()
        }
        setContent {
            // The cable out: the question has no computer any more (as SystemUI's dialog); leaving answers no
            LaunchedEffect(Unit) {
                broadcasts(app.platform.usbStateAction).first { !it.getBooleanExtra(app.platform.usbConnectedExtra, true) }
                finish()
            }
            SettingsTheme {
                StackedDialog(
                    icon = R.drawable.ic_usb,
                    title = stringResource(R.string.dialog_usb_title),
                    text = stringResource(R.string.value_key, shortFingerprint(fingerprints)),
                    answers = listOf(
                        stringResource(R.string.button_always_allow) to { answer { adb.allowUsb(true, key) } },
                        stringResource(R.string.button_only_now) to { answer { adb.allowUsb(false, key) } },
                        stringResource(R.string.button_deny) to { answer { adb.denyUsb() } },
                    ),
                    onDismiss = { answer { adb.denyUsb() } },
                )
            }
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                // Gone without an answer (the screen asleep, another app on top): no
                if (!answered && isFinishing) adb.denyUsb()
            }
        })
    }
}

/**
 * "Allow debugging on this network?" (SPEC §3.12): through `config_customAdbWifiNetworkConfirmationComponent`, with the network's `ssid` and `bssid`; the answer goes to `IAdbManager`.
 */
class WifiDebuggingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ssid = intent.getStringExtra("ssid").orEmpty()
        val bssid = intent.getStringExtra("bssid")
        val app = application as SettingsApplication
        val adb = app.adb
        if (bssid == null) {
            finish()
            return
        }
        app.platform.hideOverlays(window)
        var answered = false
        fun answer(block: () -> Unit) {
            answered = true
            block()
            finish()
        }
        setContent {
            SettingsTheme {
                StackedDialog(
                    icon = R.drawable.ic_wifi,
                    title = stringResource(R.string.dialog_wifi_debug_title, ssid),
                    text = null,
                    answers = listOf(
                        stringResource(R.string.button_always_allow) to { answer { adb.allowWifi(true, bssid) } },
                        stringResource(R.string.button_only_now) to { answer { adb.allowWifi(false, bssid) } },
                        stringResource(R.string.button_deny) to { answer { adb.denyWifi() } },
                    ),
                    onDismiss = { answer { adb.denyWifi() } },
                )
            }
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                if (!answered && isFinishing) adb.denyWifi()
            }
        })
    }
}

/** "3F:9A:…:C2" (SPEC §3.12): the fingerprint's first two bytes and its last. */
internal fun shortFingerprint(fingerprints: String): String {
    val bytes = fingerprints.split(':').filter { it.isNotEmpty() }
    return if (bytes.size <= 3) bytes.joinToString(":") else bytes.take(2).joinToString(":") + ":…:" + bytes.last()
}
