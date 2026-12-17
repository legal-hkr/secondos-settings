package sh.hnet.watch.settings.security

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SettingsTheme
import sh.hnet.watch.settings.ui.StaticLine

/**
 * The screen lock asked for by other apps (LOGIKA-4 §4), which AOSP's Settings answered and which `KeyguardManager` sends to Settings by default (callers crash without it):
 * - `android.app.action.CONFIRM_DEVICE_CREDENTIAL` (`KeyguardManager.createConfirmDeviceCredentialIntent`): "Obecny PIN" under the caller's title and description; `RESULT_OK` on the right PIN, as AOSP's `ConfirmDeviceCredentialActivity` (with no PIN set there is nothing to confirm: `RESULT_OK` at once, as AOSP);
 * - `android.app.action.SET_NEW_PASSWORD` (`DevicePolicyManager.ACTION_SET_NEW_PASSWORD`, an app that needs a screen lock): a new PIN, twice; `RESULT_OK` once a PIN is set (already set: at once).
 * Its own activity, not single-task: the caller waits for the result.
 */
class CredentialActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        val confirm = intent.action == ACTION_CONFIRM
        if (app.security.control.isSecure == !confirm) {
            // Confirming without a PIN, or asking for a lock that exists: nothing to do
            setResult(RESULT_OK)
            finish()
            return
        }
        val title = intent.getCharSequenceExtra(EXTRA_TITLE)?.toString()
        val description = intent.getCharSequenceExtra(EXTRA_DESCRIPTION)?.toString()
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                val flow = rememberPinFlow(app)
                val hint = stringResource(flow.step.hint)
                val start = {
                    flow.start(if (confirm) PinTask.CONFIRM else PinTask.SET) {
                        setResult(RESULT_OK)
                        finish()
                    }
                }
                // The keyboard at once, as for a Bluetooth PIN
                LaunchedEffect(Unit) {
                    app.security.reload()
                    start()
                }
                AppScaffold {
                    SwipeToDismissBox(onDismissed = ::cancel) { isBackground ->
                        if (isBackground) return@SwipeToDismissBox
                        SettingsList(title ?: stringResource(R.string.title_security)) { spec ->
                            description?.let { item { StaticLine(it, spec) } }
                            item {
                                NavRow(
                                    stringResource(R.string.label_pin),
                                    spec,
                                    onClick = start,
                                    modifier = Modifier.pinFlow(flow, hint),
                                    icon = R.drawable.ic_lock,
                                    enabled = !flow.busy,
                                )
                            }
                        }
                    }
                }
                PinFlowMessages(flow)
            }
        }
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    private companion object {
        const val ACTION_CONFIRM = "android.app.action.CONFIRM_DEVICE_CREDENTIAL"

        /** `KeyguardManager.EXTRA_TITLE` / `EXTRA_DESCRIPTION` (hidden): the caller's words over the field. */
        const val EXTRA_TITLE = "android.app.extra.TITLE"
        const val EXTRA_DESCRIPTION = "android.app.extra.DESCRIPTION"
    }
}
