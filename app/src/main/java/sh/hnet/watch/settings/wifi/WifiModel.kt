package sh.hnet.watch.settings.wifi

import sh.hnet.watch.settings.system.SavedNetwork
import sh.hnet.watch.settings.system.ScannedNetwork
import sh.hnet.watch.settings.system.WifiLink
import sh.hnet.watch.settings.system.WifiSecurity

/** A network's state in the list (SPEC §3.2.1). */
enum class WifiStatus { CONNECTED, NO_INTERNET, SIGN_IN, CONNECTING, WRONG_PASSWORD, SAVED, NEW, UNSUPPORTED, OUT_OF_RANGE }

/** What the current network's connection is, from Android's network callback. */
data class Connection(val available: Boolean, val validated: Boolean, val portal: Boolean, val settled: Boolean)

/**
 * A network as the list shows it: one row per name and security (two networks with one name and different security are two rows, SPEC §7), the strongest access point's signal (null: not in range), the saved network's id.
 */
data class WifiEntry(val ssid: String, val security: WifiSecurity, val signal: Int?, val status: WifiStatus, val savedId: Int?) {
    /** Of a row in a list; the security first: a name may hold any character. */
    val key: String get() = "${security.name} $ssid"
}

/** What is one network: a name and its security. Never parsed out of a string: an access point's name is any 32 bytes, NUL among them (review: one such name nearby closed Settings). */
private data class NetworkKey(val ssid: String, val security: WifiSecurity)

/**
 * The list (SPEC §3.2.1): the connected (or connecting) network first, then saved networks in range, then the others by signal; saved networks out of range only with [withOutOfRange] (the saved list).
 */
fun buildWifiList(scanned: List<ScannedNetwork>, saved: List<SavedNetwork>, link: WifiLink?, connection: Connection, withOutOfRange: Boolean = false): List<WifiEntry> {
    val strongest = scanned.groupBy { NetworkKey(it.ssid, it.security) }.mapValues { (_, aps) -> aps.maxOf { it.signal } }
    val savedByKey = saved.associateBy { NetworkKey(it.ssid, it.security) }
    val linkKey = link?.let { l -> saved.firstOrNull { it.id == l.networkId }?.let { NetworkKey(it.ssid, it.security) } ?: strongest.keys.firstOrNull { it.ssid == l.ssid } }
    // The current network is listed even when the last scan missed it
    val keys = LinkedHashSet<NetworkKey>().apply {
        linkKey?.let(::add)
        addAll(strongest.keys)
        if (withOutOfRange) addAll(savedByKey.keys)
    }
    val entries = keys.map { key ->
        val savedNetwork = savedByKey[key]
        val current = link?.takeIf { key == linkKey }
        val signal = strongest[key] ?: current?.signal
        val status = when {
            current != null -> when {
                !current.associated || !connection.available -> WifiStatus.CONNECTING
                connection.portal -> WifiStatus.SIGN_IN
                connection.validated || !connection.settled -> WifiStatus.CONNECTED
                else -> WifiStatus.NO_INTERNET
            }
            key.security == WifiSecurity.EAP -> WifiStatus.UNSUPPORTED
            savedNetwork?.wrongPassword == true -> WifiStatus.WRONG_PASSWORD
            savedNetwork != null && signal == null -> WifiStatus.OUT_OF_RANGE
            savedNetwork != null -> WifiStatus.SAVED
            else -> WifiStatus.NEW
        }
        WifiEntry(key.ssid, key.security, signal, status, savedNetwork?.id)
    }
    val linked = setOf(WifiStatus.CONNECTED, WifiStatus.NO_INTERNET, WifiStatus.SIGN_IN, WifiStatus.CONNECTING)
    return entries.sortedWith(
        compareBy<WifiEntry> {
            when {
                it.status in linked -> 0
                it.savedId != null && it.signal != null -> 1
                it.signal != null -> 2
                else -> 3
            }
        }.thenByDescending { it.signal ?: -1 }.thenBy { it.ssid.lowercase() },
    )
}

/** A password Android takes for [security] (SPEC §3.2.2): WPA 8 to 63 characters; WEP any non-empty key. */
fun passwordProblem(security: WifiSecurity, password: String): PasswordProblem? = when {
    security == WifiSecurity.WEP -> if (password.isEmpty()) PasswordProblem.SHORT else null
    password.length < 8 -> PasswordProblem.SHORT
    password.length > 63 -> PasswordProblem.LONG
    else -> null
}

enum class PasswordProblem { SHORT, LONG }

/** Band from the frequency (MHz). */
fun bandOf(frequency: Int): Band? = when (frequency) {
    in 2400..2500 -> Band.GHZ_2_4
    in 4900..5900 -> Band.GHZ_5
    in 5925..7125 -> Band.GHZ_6
    else -> null
}

enum class Band { GHZ_2_4, GHZ_5, GHZ_6 }
