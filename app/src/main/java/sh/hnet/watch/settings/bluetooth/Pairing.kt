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

/**
 * The pairing request (SPEC §3.2.8, LOGIKA §6): an ordered broadcast of the Bluetooth stack, protected (only the system sends it). Its screens come up over whatever is on screen, whether Settings started the pairing or another device asks.
 */
class PairingRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_PAIRING_REQUEST) return
        context.startActivity(Intent(context, BluetoothPairingActivity::class.java).putExtras(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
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
        if (variant == PairingVariant.CONFIRM_PASSKEY || variant == PairingVariant.CONSENT) control.confirmPairing(address, false) else control.cancelBond(address)
        // Refused: the bond's end shows nothing more
        onFinish()
    }
    val display = variant == PairingVariant.DISPLAY_PASSKEY || variant == PairingVariant.DISPLAY_PIN
    LaunchedEffect(Unit) {
        if (display && code != null) control.codeShown(address, variant, code)
    }
    when {
        variant == PairingVariant.PIN -> PinScreen(name, onPin = { control.setPin(address, it) }, onCancel = ::cancel, asking = step == Step.ASK)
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
            AlertDialog(
                visible = step == Step.ASK,
                onDismissRequest = ::cancel,
                title = { Text(stringResource(R.string.dialog_pair_title, name), textAlign = TextAlign.Center) },
                text = if (code != null && variant == PairingVariant.CONFIRM_PASSKEY) {
                    { PairingCode(code, R.string.dialog_pair_code) }
                } else {
                    null
                },
                confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = { control.confirmPairing(address, true) }) },
                dismissButton = { AlertDialogDefaults.DismissButton(onClick = ::cancel) },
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
private fun PinScreen(name: String, onPin: (String) -> Unit, onCancel: () -> Unit, asking: Boolean) {
    val entry = remember { TextEntryState() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        entry.open("")
    }
    val hint = stringResource(R.string.hint_pin)
    SwipeToDismissBox(onDismissed = onCancel) { isBackground ->
        if (isBackground || !asking) return@SwipeToDismissBox
        SettingsList(name) { spec ->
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
