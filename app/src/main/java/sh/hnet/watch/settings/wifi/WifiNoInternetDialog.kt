package sh.hnet.watch.settings.wifi

import android.net.Network
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.WifiControl
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * Android's "no internet" prompts (LOGIKA-3 §8): ConnectivityService's notification opens `<the Settings package>.wifi.WifiNoInternetDialog` by name, with `netId:` data and one of `ACTION_PROMPT_UNVALIDATED`, `ACTION_PROMPT_PARTIAL_CONNECTIVITY`, `ACTION_PROMPT_LOST_VALIDATION` (as AOSP's dialog of that name). One question: keep using the network for this connection (the check) or not (the cross). As AOSP's, it closes when the network is lost or validates, and leaving it unanswered (a swipe) counts as "no": once it is gone the network can't be accepted any more.
 */
class WifiNoInternetDialog : ComponentActivity() {
    private lateinit var control: WifiControl
    private lateinit var network: Network
    private var action: String? = null
    private var answered = false
    private var stopFollowing: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        control = app.wifi.control
        val netId = intent.data?.takeIf { it.scheme == "netId" }?.schemeSpecificPart?.toIntOrNull()
        action = intent.action
        if (netId == null || action !in ACTIONS) {
            answered = true
            finish()
            return
        }
        network = control.network(netId)
        val name = control.ssidOf(network)
        if (name == null) {
            // The network is gone (or isn't Wi-Fi): nothing to ask about
            answered = true
            finish()
            return
        }
        app.platform.hideOverlays(window)
        stopFollowing = control.followNetwork(network) {
            runOnUiThread {
                answered = true
                finish()
            }
        }
        setContent {
            SettingsTheme {
                AlertDialog(
                    visible = true,
                    onDismissRequest = ::finish,
                    icon = { Icon(painterResource(R.drawable.ic_wifi), contentDescription = null) },
                    title = {
                        Text(stringResource(if (action == ACTION_PARTIAL) R.string.dialog_partial_title else R.string.dialog_no_internet_title, name), textAlign = TextAlign.Center)
                    },
                    text = {
                        Text(
                            stringResource(
                                when (action) {
                                    ACTION_PARTIAL -> R.string.dialog_partial_text
                                    ACTION_LOST -> R.string.dialog_lost_internet_text
                                    else -> R.string.dialog_no_internet_text
                                },
                            ),
                            textAlign = TextAlign.Center,
                        )
                    },
                    confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = { answer(true) }) },
                    dismissButton = { AlertDialogDefaults.DismissButton(onClick = { answer(false) }) },
                )
            }
        }
    }

    private fun answer(keep: Boolean) {
        answered = true
        when (action) {
            ACTION_UNVALIDATED -> control.acceptUnvalidated(network, keep)
            ACTION_PARTIAL -> control.acceptPartialConnectivity(network, keep)
            ACTION_LOST -> if (!keep) control.avoidUnvalidated(network)
        }
        finish()
    }

    override fun onDestroy() {
        stopFollowing?.invoke()
        // Gone without an answer (AOSP's `onDestroy`): the network can't be accepted later, so it is refused now
        if (isFinishing && !answered) {
            when (action) {
                ACTION_UNVALIDATED -> control.acceptUnvalidated(network, false)
                ACTION_PARTIAL -> control.acceptPartialConnectivity(network, false)
            }
        }
        super.onDestroy()
    }

    private companion object {
        /** `ConnectivityManager.ACTION_PROMPT_*` (hidden). */
        const val ACTION_UNVALIDATED = "android.net.conn.PROMPT_UNVALIDATED"
        const val ACTION_PARTIAL = "android.net.conn.PROMPT_PARTIAL_CONNECTIVITY"
        const val ACTION_LOST = "android.net.conn.PROMPT_LOST_VALIDATION"
        val ACTIONS = setOf(ACTION_UNVALIDATED, ACTION_PARTIAL, ACTION_LOST)
    }
}
