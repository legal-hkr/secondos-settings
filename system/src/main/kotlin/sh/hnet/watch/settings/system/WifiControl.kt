package sh.hnet.watch.settings.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import java.util.concurrent.Executor

/** How a network is secured, as far as Settings deals with it (SPEC §3.2.1, §3.2.5). */
enum class WifiSecurity {
    OPEN,
    OWE,
    WEP,
    PSK,
    SAE,
    EAP;

    /** A password is typed to join. */
    val needsPassword: Boolean get() = this == WEP || this == PSK || this == SAE

    companion object {
        /**
         * From a scan result's capabilities ("[WPA2-PSK-CCMP][RSN-PSK+SAE-CCMP][ESS]"): Android 11 has no security type in its scan API. EAP first (enterprise), then SAE without PSK (WPA3 only), PSK (WPA2, and the WPA2/WPA3 transition, which a PSK configuration joins), OWE, WEP; else open.
         */
        fun fromCapabilities(capabilities: String): WifiSecurity = when {
            "EAP" in capabilities -> EAP
            "SAE" in capabilities && "PSK" !in capabilities -> SAE
            "PSK" in capabilities -> PSK
            "OWE" in capabilities -> OWE
            "WEP" in capabilities -> WEP
            else -> OPEN
        }
    }
}

/** A network a scan found: one access point (the app merges them by name and security). [level] in dBm, [signal] 0 (weak) to 3 (excellent). */
data class ScannedNetwork(val ssid: String, val level: Int, val signal: Int, val frequency: Int, val security: WifiSecurity)

/** A saved network. [wrongPassword]: Android disabled it after its password was rejected. */
data class SavedNetwork(
    val id: Int,
    val ssid: String,
    val security: WifiSecurity,
    val hidden: Boolean,
    val wrongPassword: Boolean,
    val randomMac: Boolean,
    val autoJoin: Boolean,
)

/** The current connection: its network's id and name, the signal (dBm and 0–3), the link speed (Mb/s) and frequency (MHz); [associated] once the supplicant finished (else it is still connecting). */
data class WifiLink(val networkId: Int, val ssid: String, val level: Int, val signal: Int, val linkSpeed: Int, val frequency: Int, val associated: Boolean)

/**
 * Wi-Fi as Android 11 has it (LOGIKA §4): the public calls and the system API Settings holds `NETWORK_SETTINGS` for. Every call here is the platform's of API 30, the watch's; `WifiConfiguration` is deprecated from API 29 on, but on Android 11 it is the only type `connect`, `save` and the saved networks use.
 */
@Suppress("DEPRECATION")
class WifiControl(context: Context) {
    /** The saved networks changed (system API broadcast, `WifiManager.CONFIGURED_NETWORKS_CHANGED_ACTION`). */
    val configuredChangedAction: String = WifiManager.CONFIGURED_NETWORKS_CHANGED_ACTION

    private val wifi: WifiManager = context.getSystemService(WifiManager::class.java)
    private val connectivity: ConnectivityManager = context.getSystemService(ConnectivityManager::class.java)

    val enabled: Boolean get() = wifi.isWifiEnabled

    /** Turning on (true) or off (false); null when settled. */
    val changingTo: Boolean? get() = when (wifi.wifiState) {
        WifiManager.WIFI_STATE_ENABLING -> true
        WifiManager.WIFI_STATE_DISABLING -> false
        else -> null
    }

    /** On or off (the only way on Android 11; deprecated for ordinary apps). */
    fun setEnabled(on: Boolean): Boolean = wifi.setWifiEnabled(on)

    /** Asks for a scan; results come with `SCAN_RESULTS_AVAILABLE_ACTION`. `NETWORK_SETTINGS` lifts Android's scan throttling. */
    fun scan(): Boolean = wifi.startScan()

    /** The last scan's access points with a name. */
    fun scanned(): List<ScannedNetwork> = wifi.scanResults.orEmpty()
        .filter { !it.SSID.isNullOrEmpty() }
        .map(::scannedNetwork)

    /** An access point as Settings lists it. */
    fun scannedNetwork(result: ScanResult) = ScannedNetwork(result.SSID, result.level, signal(result.level), result.frequency, WifiSecurity.fromCapabilities(result.capabilities.orEmpty()))

    /**
     * The saved networks with their state (selection status, MAC choice: `NETWORK_SETTINGS` gets them), their passwords masked – Settings never needs them back (SPEC §3.2.2), so it doesn't read them (review: not `getPrivilegedConfiguredNetworks`).
     */
    fun saved(): List<SavedNetwork> = wifi.configuredNetworks.orEmpty().map { config ->
        SavedNetwork(
            id = config.networkId,
            ssid = unquote(config.SSID),
            security = securityOf(config),
            hidden = config.hiddenSSID,
            wrongPassword = config.networkSelectionStatus.networkSelectionDisableReason == WifiConfiguration.NetworkSelectionStatus.DISABLED_BY_WRONG_PASSWORD,
            randomMac = config.macRandomizationSetting != WifiConfiguration.RANDOMIZATION_NONE,
            autoJoin = config.allowAutojoin,
        )
    }

    /** The connection Wi-Fi has now, or null. */
    fun link(): WifiLink? {
        val info = wifi.connectionInfo ?: return null
        if (info.networkId == -1) return null
        return WifiLink(info.networkId, unquote(info.ssid.orEmpty()), info.rssi, signal(info.rssi), info.linkSpeed, info.frequency, info.supplicantState == SupplicantState.COMPLETED)
    }

    /** The watch's own Wi-Fi MAC address (not the random one networks see). */
    fun deviceMac(): String? = wifi.factoryMacAddresses.firstOrNull()

    /** Joins a new network with [password] (null for open ones), saving it; [hidden] for a network that doesn't announce its name. [done] gets whether Android took the request. */
    fun connect(ssid: String, security: WifiSecurity, password: String?, hidden: Boolean, done: (Boolean) -> Unit) {
        wifi.connect(config(ssid, security, password, hidden), listener(done))
    }

    private fun config(ssid: String, security: WifiSecurity, password: String?, hidden: Boolean) = WifiConfiguration().apply {
        SSID = quote(ssid)
        hiddenSSID = hidden
        setSecurityParams(
            when (security) {
                WifiSecurity.OPEN -> WifiConfiguration.SECURITY_TYPE_OPEN
                WifiSecurity.OWE -> WifiConfiguration.SECURITY_TYPE_OWE
                WifiSecurity.WEP -> WifiConfiguration.SECURITY_TYPE_WEP
                // WPA2, and the WPA2/WPA3 transition: Android 11 moves a PSK network to SAE when the access point offers it
                WifiSecurity.PSK -> WifiConfiguration.SECURITY_TYPE_PSK
                WifiSecurity.SAE -> WifiConfiguration.SECURITY_TYPE_SAE
                WifiSecurity.EAP -> WifiConfiguration.SECURITY_TYPE_EAP
            },
        )
        if (password != null) {
            when (security) {
                WifiSecurity.PSK, WifiSecurity.SAE -> preSharedKey = quote(password)
                WifiSecurity.WEP -> {
                    // A WEP key in hexadecimal (10, 26 or 58 digits) goes as is, any other as text
                    wepKeys[0] = if (password.length in setOf(10, 26, 58) && password.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) password else quote(password)
                    wepTxKeyIndex = 0
                }
                else -> Unit
            }
        }
    }

    /** Joins a saved network. */
    fun connect(networkId: Int, done: (Boolean) -> Unit) = wifi.connect(networkId, listener(done))

    /** Forgets a saved network. */
    fun forget(networkId: Int, done: (Boolean) -> Unit) = wifi.forget(networkId, listener(done))

    /** Whether Android joins the network by itself. */
    fun setAutoJoin(networkId: Int, on: Boolean) = wifi.allowAutojoin(networkId, on)

    /** The MAC address the network sees: a random one (Android 11's default) or the device's; saved, then the network is joined again. */
    fun setRandomMac(networkId: Int, random: Boolean, done: (Boolean) -> Unit) {
    // The masked password is left as it is by save() (WifiConfigManager keeps the stored one)
    val config = wifi.configuredNetworks.orEmpty().firstOrNull { it.networkId == networkId } ?: return done(false)
    config.macRandomizationSetting = if (random) WifiConfiguration.RANDOMIZATION_PERSISTENT else WifiConfiguration.RANDOMIZATION_NONE
    wifi.save(config, listener { saved -> if (saved) connect(networkId, done) else done(false) })
    }

    /** Opens the sign-in app for a network with a captive portal (hidden API, `NETWORK_SETTINGS`): Android starts it (`ACTION_CAPTIVE_PORTAL_SIGN_IN`), with the portal's binder. */
    fun openSignIn(network: Network) {
        connectivity.startCaptivePortalApp(network)
    }

    /**
     * Follows an app's request for a particular network (`WifiNetworkSpecifier`): Android asks the system's Settings to let the user choose among the networks that match (`WifiNetworkFactory`, the action of AOSP's `NetworkRequestDialogActivity`). [matches] gets them, and the user's choice goes back through it.
     */
    fun followNetworkRequest(listener: NetworkRequestListener, executor: Executor): NetworkRequestSession {
        val matches = NetworkRequestMatches(listener, ::scannedNetwork)
        wifi.registerNetworkRequestMatchCallback(executor, matches)
        // A choice is given as the network's name and security: Android takes the credentials from the app's request
        return NetworkRequestSession(
            select = { matches.select(config(it.ssid, it.security, password = null, hidden = false)) },
            reject = matches::reject,
            stop = { wifi.unregisterNetworkRequestMatchCallback(matches) },
        )
    }

    /** The network of ConnectivityService's "no internet" prompts (`netId:` data; hidden constructor, as AOSP's `WifiNoInternetDialog`). */
    fun network(netId: Int): Network = Network(netId)

    /** The Wi-Fi name of [network], or null when it isn't Wi-Fi or is gone. */
    fun ssidOf(network: Network): String? = connectivity.getNetworkCapabilities(network)?.ssid?.let(::unquote)

    /**
     * Follows [network] while a "no internet" question is open, as AOSP's dialog: [onSettled] when it is lost or validates (the question no longer applies). A request for every network (`clearCapabilities`, hidden on Android 11). Gives what stops following.
     */
    fun followNetwork(network: Network, onSettled: () -> Unit): () -> Unit {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(lost: Network) {
                if (lost == network) onSettled()
            }

            override fun onCapabilitiesChanged(changed: Network, capabilities: NetworkCapabilities) {
                if (changed == network && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) onSettled()
            }
        }
        connectivity.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(), callback)
        return { connectivity.unregisterNetworkCallback(callback) }
    }

    /** Keeps (or drops) a network that has no internet, for this connection (`NETWORK_SETTINGS`). */
    fun acceptUnvalidated(network: Network, accept: Boolean) = connectivity.setAcceptUnvalidated(network, accept, false)

    /** Keeps (or drops) a network with limited internet, for this connection. */
    fun acceptPartialConnectivity(network: Network, accept: Boolean) = connectivity.setAcceptPartialConnectivity(network, accept, false)

    /** Stops preferring a network that lost its internet. */
    fun avoidUnvalidated(network: Network) = connectivity.setAvoidUnvalidated(network)

    /** 0 (weak) to 3 (excellent), from Android's own levels. */
    private fun signal(rssi: Int): Int {
        val max = wifi.maxSignalLevel.coerceAtLeast(1)
        return (wifi.calculateSignalLevel(rssi) * 3 + max / 2) / max
    }

    private fun listener(done: (Boolean) -> Unit) = WifiActionListener(done)

    private fun securityOf(config: WifiConfiguration): WifiSecurity {
        val keys = config.allowedKeyManagement
        return when {
            keys.get(WifiConfiguration.KeyMgmt.WPA_EAP) || keys.get(WifiConfiguration.KeyMgmt.IEEE8021X) || keys.get(WifiConfiguration.KeyMgmt.SUITE_B_192) -> WifiSecurity.EAP
            keys.get(WifiConfiguration.KeyMgmt.SAE) -> WifiSecurity.SAE
            keys.get(WifiConfiguration.KeyMgmt.WPA_PSK) -> WifiSecurity.PSK
            keys.get(WifiConfiguration.KeyMgmt.OWE) -> WifiSecurity.OWE
            config.wepKeys.any { it != null } -> WifiSecurity.WEP
            else -> WifiSecurity.OPEN
        }
    }

    companion object {
        fun quote(text: String): String = "\"" + text + "\""

        /** A name as Android stores it: in quotes when it is text. */
        fun unquote(text: String): String = if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) text.substring(1, text.length - 1) else text
    }
}

/**
 * Wi-Fi's answer to `connect`, `save` and `forget`: whether Android took the request. A named class kept as it is by the app's R8 rules – R8 knows only the public API, not this system interface, so it would drop the methods of an unnamed implementation as unused (owner's test: the first answer crashed Settings, `AbstractMethodError`).
 */
class WifiActionListener(private val done: (Boolean) -> Unit) : WifiManager.ActionListener {
    override fun onSuccess() = done(true)

    override fun onFailure(reason: Int) = done(false)
}

/** What Settings hears of an app's network request: the networks that match, Android giving up, and how the chosen one went. */
interface NetworkRequestListener {
    fun onMatches(networks: List<ScannedNetwork>)
    fun onAbort()
    fun onConnected(success: Boolean)
}

/** An app's network request being followed: answer it with [select] or [reject], and [stop] following when the screen goes. */
class NetworkRequestSession(val select: (ScannedNetwork) -> Boolean, val reject: () -> Unit, val stop: () -> Unit)

/**
 * Android's side of an app's network request (`WifiManager.NetworkRequestMatchCallback`, system API): a named class kept as it is by the app's R8 rules, like [WifiActionListener]. The choice goes back with [select], or the request is refused with [reject].
 */
// WifiConfiguration is how Android 11 names a network here (deprecated for apps from API 29; this system API has nothing else)
@Suppress("DEPRECATION")
class NetworkRequestMatches(private val listener: NetworkRequestListener, private val toNetwork: (ScanResult) -> ScannedNetwork) : WifiManager.NetworkRequestMatchCallback {
    private var selection: WifiManager.NetworkRequestUserSelectionCallback? = null

    override fun onUserSelectionCallbackRegistration(userSelectionCallback: WifiManager.NetworkRequestUserSelectionCallback) {
        selection = userSelectionCallback
    }

    override fun onAbort() = listener.onAbort()

    override fun onMatch(scanResults: List<ScanResult>) = listener.onMatches(scanResults.map(toNetwork).distinctBy { it.ssid })

    override fun onUserSelectionConnectSuccess(wifiConfiguration: WifiConfiguration) = listener.onConnected(true)

    override fun onUserSelectionConnectFailure(wifiConfiguration: WifiConfiguration) = listener.onConnected(false)

    /** False when Android hasn't given a way to answer yet. */
    fun select(config: WifiConfiguration): Boolean = selection?.let { it.select(config); true } ?: false

    fun reject() {
        selection?.reject()
    }
}
