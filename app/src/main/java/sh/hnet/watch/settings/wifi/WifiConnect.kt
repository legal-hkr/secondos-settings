package sh.hnet.watch.settings.wifi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.WifiSecurity

/** A connection attempt's phase (SPEC §3.2.2): typing, connecting, then connected, a wrong password, or not connected. */
enum class AttemptPhase { IDLE, CONNECTING, CONNECTED, WRONG_PASSWORD, FAILED }

/** One network's connection attempts: [start] sends the network to Android and follows it until it ends. */
@Stable
class ConnectAttempt(private val app: SettingsApplication, val ssid: String) {
    var phase by mutableStateOf(AttemptPhase.IDLE)
    internal var round by mutableIntStateOf(0)
    internal var security = WifiSecurity.OPEN

    fun start(security: WifiSecurity, password: String?, hidden: Boolean) {
        this.security = security
        phase = AttemptPhase.CONNECTING
        round++
        app.wifi.control.connect(ssid, security, password, hidden) { taken -> if (!taken && phase == AttemptPhase.CONNECTING) phase = AttemptPhase.FAILED }
    }
}

@Composable
fun rememberConnectAttempt(app: SettingsApplication, ssid: String): ConnectAttempt {
    val attempt = remember(ssid) { ConnectAttempt(app, ssid) }
    FollowAttempt(app, attempt)
    return attempt
}

/**
 * Follows an attempt (SPEC §3.2.2): connected once Android has the network under that name; a wrong password when Android disables the saved network for it – only a fresh mark (a network marked before the attempt must first be cleared by it, as joining again does); Wi-Fi turned off or 30 s without a result: not connected.
 */
@Composable
private fun FollowAttempt(app: SettingsApplication, attempt: ConnectAttempt) {
    // Keyed on the attempt too: a hidden network's new name is a new attempt, whose rounds start again (review)
    LaunchedEffect(attempt, attempt.round) {
        if (attempt.phase != AttemptPhase.CONNECTING) return@LaunchedEffect
        val security = attempt.security
        var markedBefore: Boolean? = null
        var cleared = false
        val result = withTimeoutOrNull(TIMEOUT_MS) {
            app.wifi.state.first { state ->
                val saved = state.saved.firstOrNull { it.ssid == attempt.ssid && it.security == security }
                val wrong = saved?.wrongPassword == true
                if (markedBefore == null) markedBefore = wrong
                if (!wrong) cleared = true
                when {
                    !state.enabled -> {
                        attempt.phase = AttemptPhase.FAILED
                        true
                    }
                    state.link?.let { it.ssid == attempt.ssid && it.associated } == true && state.connection.available -> {
                        attempt.phase = AttemptPhase.CONNECTED
                        true
                    }
                    wrong && (cleared || markedBefore == false) -> {
                        attempt.phase = AttemptPhase.WRONG_PASSWORD
                        true
                    }
                    else -> false
                }
            }
        }
        if (result == null && attempt.phase == AttemptPhase.CONNECTING) attempt.phase = AttemptPhase.FAILED
    }
}

private const val TIMEOUT_MS = 30_000L
