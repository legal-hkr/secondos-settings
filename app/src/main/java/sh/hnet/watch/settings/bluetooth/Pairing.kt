package sh.hnet.watch.settings.bluetooth

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.flow.filter
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.BluetoothControl
import sh.hnet.watch.settings.system.PairingVariant
import sh.hnet.watch.settings.ui.EditableRow
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SettingsTheme
import sh.hnet.watch.settings.ui.SuccessPopup
import sh.hnet.watch.settings.ui.TextEntrySpec
import sh.hnet.watch.settings.ui.TextEntryState
import androidx.wear.compose.material3.IconButtonColors
import androidx.wear.compose.material3.IconButtonDefaults
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.system.startActivityForUser

/**
 * The pairing request (SPEC §3.2.8, LOGIKA §6): an ordered broadcast of the Bluetooth stack, protected (only the system sends it). Its screens come up over whatever is on screen, whether Settings started the pairing or another device asks.
 */
class PairingRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_PAIRING_REQUEST) return
        // The phone pairing from the pairing screen (D49 A): the watch pairs "without a code" and accepts it by itself
        val address = BluetoothControl.addressOf(intent)
        if (address != null && BluetoothControl.variantOf(intent) == PairingVariant.CONSENT) {
            val app = context.applicationContext as SettingsApplication
            if (app.phone.claimsPairing(address)) {
                app.bluetooth.control.confirmPairing(address, true)
                return
            }
        }
        context.startActivityForUser(Intent(context, BluetoothPairingActivity::class.java).putExtras(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
}

/**
 * A device's request for the watch's phonebook, messages or SIM (LOGIKA-3 §8; Bluetooth's pairing UI package is Settings, SecondOS's overlay): refused at once – the watch shares none of them (PBAP and MAP are off), and a request left unanswered keeps the device waiting.
 */
class AccessRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CONNECTION_ACCESS_REQUEST) return
        (context.applicationContext as SettingsApplication).bluetooth.control.refuseAccess(intent)
    }

    private companion object {
        /** `BluetoothDevice.ACTION_CONNECTION_ACCESS_REQUEST` (hidden). */
        const val ACTION_CONNECTION_ACCESS_REQUEST = "android.bluetooth.device.action.CONNECTION_ACCESS_REQUEST"
    }
}

/** A pairing's step on screen. */
private enum class Step { ASK, DONE, FAILED }

/**
 * The pairing screens (SPEC §3.2.8): compare a passkey, consent, type a PIN (the number pad at once), or show a code to type on the other device (LOGIKA §6, not in the SPEC: the code with only "Anuluj", acknowledged to the stack as soon as it shows); then "Sparowano" or "Nie sparowano". A black window of its own, finished back to whatever was on screen; no other app's window drawn over it (as AOSP's pairing dialog).
 */
class BluetoothPairingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val address = BluetoothControl.addressOf(intent)
        val variant = BluetoothControl.variantOf(intent)
        val app = application as SettingsApplication
        if (address == null || variant == PairingVariant.UNSUPPORTED) {
            // A variant Settings can't answer (passkey entry on the watch) is refused at once, not left to time out (review)
            address?.let(app.bluetooth.control::cancelBond)
            finish()
            return
        }
        app.platform.hideOverlays(window)
        val code = BluetoothControl.pairingCode(intent)
        setContent {
            SettingsTheme {
                AppScaffold {
                    PairingScreen(app, address, variant, code, onFinish = ::finish)
                }
            }
        }
    }
}

@Composable
private fun PairingScreen(app: SettingsApplication, address: String, variant: PairingVariant, code: String?, onFinish: () -> Unit) {
    val control = app.bluetooth.control
    val name = remember { control.item(address)?.name ?: address }
    var step by remember { mutableStateOf(Step.ASK) }
    // Confirmed or the PIN given: the watch waits for the other device (owner's test: the dialog looked untouched for 11 s)
    var waiting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // The bond's end decides: paired, or not (refused, a wrong PIN, timed out, cancelled)
    LaunchedEffect(Unit) {
        context.broadcasts(BluetoothDevice.ACTION_BOND_STATE_CHANGED).filter { BluetoothControl.addressOf(it) == address }.collect { intent ->
            when (BluetoothControl.bondState(intent)) {
                BluetoothDevice.BOND_BONDED -> step = Step.DONE
                BluetoothDevice.BOND_NONE -> if (step == Step.ASK) step = Step.FAILED
            }
        }
    }
    fun cancel() {
        if (waiting) {
            // Already answered (a swipe while waiting): the bond is cancelled and its end shows "Nie sparowano" (review)
            control.cancelBond(address)
            return
        }
        if (variant == PairingVariant.CONFIRM_PASSKEY || variant == PairingVariant.CONSENT) control.confirmPairing(address, false) else control.cancelBond(address)
        // Refused: the bond's end shows nothing more
        onFinish()
    }
    val display = variant == PairingVariant.DISPLAY_PASSKEY || variant == PairingVariant.DISPLAY_PIN
    LaunchedEffect(Unit) {
        if (display && code != null) control.codeShown(address, variant, code)
    }
    when {
        variant == PairingVariant.PIN -> PinScreen(
            name,
            onPin = {
                waiting = true
                control.setPin(address, it)
            },
            onCancel = ::cancel,
            asking = step == Step.ASK,
            waiting = waiting,
        )
        display -> {
            // The other device types the code: nothing to confirm, only to cancel; the result follows by itself
            AlertDialog(
                visible = step == Step.ASK,
                onDismissRequest = ::cancel,
                title = { Text(stringResource(R.string.dialog_pair_title, name), textAlign = TextAlign.Center) },
                text = code?.let { { PairingCode(it, R.string.dialog_pair_type_code) } },
            ) {
                item {
                    Button(
                        onClick = ::cancel,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        label = { Text(stringResource(R.string.button_cancel)) },
                    )
                }
            }
        }
        else -> {
            val shownCode = code?.takeIf { variant == PairingVariant.CONFIRM_PASSKEY }
            AlertDialog(
                visible = step == Step.ASK,
                onDismissRequest = ::cancel,
                title = { Text(stringResource(R.string.dialog_pair_title, name), textAlign = TextAlign.Center) },
                text = if (shownCode != null || waiting) {
                    {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            shownCode?.let { PairingCode(it, R.string.dialog_pair_code) }
                            if (waiting) Text(stringResource(R.string.label_waiting_other), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    null
                },
                // While waiting the buttons are inactive: Wear M3 1.7's dialog buttons take no `enabled`, so its own disabled colors, and a tap does nothing
                confirmButton = {
                    val colors = IconButtonDefaults.filledIconButtonColors()
                    AlertDialogDefaults.ConfirmButton(
                        onClick = {
                            if (!waiting) {
                                waiting = true
                                control.confirmPairing(address, true)
                            }
                        },
                        colors = if (waiting) colors.inactive() else colors,
                    )
                },
                dismissButton = {
                    val colors = IconButtonDefaults.filledTonalIconButtonColors()
                    AlertDialogDefaults.DismissButton(onClick = { if (!waiting) cancel() }, colors = if (waiting) colors.inactive() else colors)
                },
            )
        }
    }
    SuccessPopup(step == Step.DONE, stringResource(R.string.msg_paired), onFinish)
    FailurePopup(step == Step.FAILED, stringResource(R.string.msg_not_paired), onDismiss = onFinish)
}

/** The code in its dialog (SPEC §3.2.8): the line, then the digits in `numeralMedium`, in groups of three. */
@Composable
private fun PairingCode(code: String, line: Int) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(line), textAlign = TextAlign.Center)
        Text(groupDigits(code), style = MaterialTheme.typography.numeralMedium, textAlign = TextAlign.Center)
    }
}

/** "482913" as "482 913" (SPEC §2.1). */
internal fun groupDigits(code: String): String = code.chunked(3).joinToString(" ")

/** A PIN for the other device (SPEC §3.2.8): the number pad at once (no trackpad, keyboard addendum 2), Done sends it, Back cancels. */
@Composable
private fun PinScreen(name: String, onPin: (String) -> Unit, onCancel: () -> Unit, asking: Boolean, waiting: Boolean) {
    val entry = remember { TextEntryState() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        entry.open("")
    }
    val hint = stringResource(R.string.hint_pin)
    SwipeToDismissBox(onDismissed = onCancel) { isBackground ->
        if (isBackground || !asking) return@SwipeToDismissBox
        SettingsList(name) { spec ->
            if (waiting) {
                item { StaticLine(stringResource(R.string.label_waiting_other), spec) }
                return@SettingsList
            }
            item {
                EditableRow(
                    label = stringResource(R.string.hint_pin),
                    value = null,
                    entry = entry,
                    entrySpec = TextEntrySpec(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE, hint),
                    initial = "",
                    onAction = { pin -> if (pin.isNotEmpty()) onPin(pin) },
                    spec = spec,
                )
            }
        }
    }
}

/** A dialog button's look while it can't act: its own disabled colors. */
private fun IconButtonColors.inactive() = copy(containerColor = disabledContainerColor, contentColor = disabledContentColor)
