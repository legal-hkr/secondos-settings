package sh.hnet.watch.settings.wifi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * The launcher's entry for a network that needs a password (SPEC §3.2.3): `sh.hnet.watch.settings.action.WIFI_CONNECT` with the network's name and security, under a signature permission the launcher holds. Its own task out of recents: straight at the keyboard, and after "Połączono" or Back it finishes and the launcher is on screen again.
 */
class WifiConnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ssid = intent.getStringExtra(EXTRA_SSID)
        val security = securityOf(intent.getIntExtra(EXTRA_SECURITY, -1))
        if (ssid.isNullOrEmpty() || security == null || !security.needsPassword) {
            finish()
            return
        }
        val app = application as SettingsApplication
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                AppScaffold {
                    SwipeToDismissBox(onDismissed = ::finish) { isBackground ->
                        if (!isBackground) WifiConnectScreen(app, ssid, security, onConnected = ::finish)
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_SSID = "sh.hnet.watch.settings.extra.SSID"
        const val EXTRA_SECURITY = "sh.hnet.watch.settings.extra.SECURITY"

        /** `WifiConfiguration.SECURITY_TYPE_*` (Android 11's values) as Settings' security; enterprise and unknown: none. */
        fun securityOf(type: Int): WifiSecurity? = when (type) {
            0 -> WifiSecurity.OPEN
            1 -> WifiSecurity.WEP
            2 -> WifiSecurity.PSK
            4 -> WifiSecurity.SAE
            6 -> WifiSecurity.OWE
            else -> null
        }
    }
}
