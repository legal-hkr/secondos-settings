package sh.hnet.watch.settings.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.SystemClock
import java.net.Inet4Address
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sh.hnet.watch.settings.state.PendingSwitch
import sh.hnet.watch.settings.state.SwitchState
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.SavedNetwork
import sh.hnet.watch.settings.system.ScannedNetwork
import sh.hnet.watch.settings.system.WifiControl
import sh.hnet.watch.settings.system.WifiLink

/** Wi-Fi as the screens show it (SPEC §3.2.1, §3.2.6). [network]: the Wi-Fi network Android has, for the sign-in page and its address. */
data class WifiState(
    val enabled: Boolean,
    val scanning: Boolean,
    val scanned: List<ScannedNetwork>,
    val saved: List<SavedNetwork>,
    val link: WifiLink?,
    val connection: Connection,
    val network: Network?,
    val ip: String?,
    /** The switch: turning on or off shows at once (owner's test). */
    val switch: SwitchState,
) {
    fun entries(withOutOfRange: Boolean = false): List<WifiEntry> = buildWifiList(scanned, saved, link, connection, withOutOfRange)

    companion object {
        val Initial = WifiState(false, false, emptyList(), emptyList(), null, Connection(false, false, false, false), null, null, SwitchState(on = false, busy = false))
    }
}

/**
 * Wi-Fi's state, followed while a screen collects it (LOGIKA §2, §4).
 */
class WifiRepository(context: Context, val control: WifiControl, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val scanning = MutableStateFlow(false)
    private val power = PendingSwitch(scope, SWITCH_TIMEOUT_MS)

    private data class Net(val network: Network?, val caps: NetworkCapabilities?, val ip: String?, val since: Long)

    private val net: Flow<Net> = callbackFlow {
        var current = Net(null, null, null, 0)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                current = Net(network, null, null, SystemClock.elapsedRealtime())
                trySend(current)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                current = current.copy(network = network, caps = capabilities)
                trySend(current)
            }

            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                current = current.copy(network = network, ip = properties.linkAddresses.firstOrNull { it.address is Inet4Address }?.address?.hostAddress)
                trySend(current)
            }

            override fun onLost(network: Network) {
                current = Net(null, null, null, 0)
                trySend(current)
            }
        }
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        connectivity.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
        trySend(current)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }

    /** Ticks while a network validates: "Połączono, brak Internetu" only once Android had time to check (no flash right after joining). */
    private val settleTicks: Flow<Unit> = callbackFlow {
        val job = scope.launch {
            while (true) {
                delay(SETTLE_MS)
                trySend(Unit)
            }
        }
        awaitClose { job.cancel() }
    }

    val state: StateFlow<WifiState> = combine(
        merge(
            app.broadcasts(
                WifiManager.WIFI_STATE_CHANGED_ACTION,
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION,
                WifiManager.NETWORK_STATE_CHANGED_ACTION,
                WifiManager.RSSI_CHANGED_ACTION,
                control.configuredChangedAction,
            ).map { intent ->
                when (intent.action) {
                    WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> scanning.value = false
                    WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                        val turning = setOf(WifiManager.WIFI_STATE_ENABLING, WifiManager.WIFI_STATE_DISABLING)
                        if (intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) in turning || intent.getIntExtra(WifiManager.EXTRA_PREVIOUS_WIFI_STATE, -1) in turning) power.began()
                    }
                }
            },
            settleTicks,
        ).onStart { emit(Unit) },
        net,
        scanning,
        power.target,
    ) { _, net, scanning, target ->
        val caps = net.caps
        val changingTo = control.changingTo
        power.report(if (changingTo != null) null else control.enabled)
        val available = net.network != null
        WifiState(
            enabled = control.enabled,
            scanning = scanning,
            scanned = control.scanned(),
            saved = control.saved(),
            link = control.link(),
            connection = Connection(
                available = available,
                validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
                portal = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true,
                settled = available && SystemClock.elapsedRealtime() - net.since >= SETTLE_MS,
            ),
            network = net.network,
            ip = net.ip,
            switch = SwitchState.of(control.enabled, changingTo, target),
        )
    }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_MS), WifiState.Initial)

    fun scan() {
        if (control.enabled && control.scan()) scanning.value = true
    }

    fun setEnabled(on: Boolean) {
        power.ask(on)
        if (!control.setEnabled(on)) power.drop()
    }

    /** Forgets a saved network: asked first on the screen (owner, 16 Dec 2026: on the watch every removal asks, no Undo). */
    fun forget(networkId: Int) {
        control.forget(networkId) {}
    }

    private companion object {
        const val STOP_MS = 5_000L
        const val SETTLE_MS = 5_000L

        /** Wi-Fi turns on or off within seconds; a change that never began is given up after this. */
        const val SWITCH_TIMEOUT_MS = 20_000L
    }
}
