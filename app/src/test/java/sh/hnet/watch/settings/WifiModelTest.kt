package sh.hnet.watch.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sh.hnet.watch.settings.system.SavedNetwork
import sh.hnet.watch.settings.system.ScannedNetwork
import sh.hnet.watch.settings.system.WifiLink
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.wifi.Band
import sh.hnet.watch.settings.wifi.Connection
import sh.hnet.watch.settings.wifi.PasswordProblem
import sh.hnet.watch.settings.wifi.WifiStatus
import sh.hnet.watch.settings.wifi.bandOf
import sh.hnet.watch.settings.wifi.buildWifiList
import sh.hnet.watch.settings.wifi.passwordProblem

class WifiModelTest {
    private fun scanned(ssid: String, signal: Int, security: WifiSecurity = WifiSecurity.PSK) = ScannedNetwork(ssid, -50, signal, 2412, security)

    private fun saved(id: Int, ssid: String, security: WifiSecurity = WifiSecurity.PSK, wrong: Boolean = false) = SavedNetwork(id, ssid, security, hidden = false, wrongPassword = wrong, randomMac = true, autoJoin = true)

    private val none = Connection(available = false, validated = false, portal = false, settled = false)
    private val online = Connection(available = true, validated = true, portal = false, settled = true)

    @Test
    fun `connected first, then saved in range, then the others by signal`() {
        val list = buildWifiList(
            scanned = listOf(scanned("Kawiarnia", 3), scanned("Dom", 1), scanned("Biuro", 2), scanned("Sąsiedzi", 2)),
            saved = listOf(saved(1, "Dom"), saved(2, "Biuro")),
            link = WifiLink(1, "Dom", -70, 1, 72, 2412, associated = true),
            connection = online,
        )
        assertEquals(listOf("Dom", "Biuro", "Kawiarnia", "Sąsiedzi"), list.map { it.ssid })
        assertEquals(listOf(WifiStatus.CONNECTED, WifiStatus.SAVED, WifiStatus.NEW, WifiStatus.NEW), list.map { it.status })
    }

    @Test
    fun `one name with two securities is two rows, an access point's strongest signal counts`() {
        val list = buildWifiList(
            scanned = listOf(scanned("Hotel", 1, WifiSecurity.OPEN), scanned("Hotel", 2, WifiSecurity.PSK), scanned("Hotel", 3, WifiSecurity.PSK)),
            saved = emptyList(),
            link = null,
            connection = none,
        )
        assertEquals(2, list.size)
        assertEquals(3, list.first { it.security == WifiSecurity.PSK }.signal)
    }

    @Test
    fun `states of the current network and of saved ones`() {
        fun statusWith(connection: Connection, associated: Boolean = true) = buildWifiList(listOf(scanned("Dom", 3)), listOf(saved(1, "Dom")), WifiLink(1, "Dom", -40, 3, 400, 5180, associated), connection).single().status
        assertEquals(WifiStatus.CONNECTING, statusWith(online, associated = false))
        assertEquals(WifiStatus.CONNECTING, statusWith(none))
        assertEquals(WifiStatus.SIGN_IN, statusWith(online.copy(validated = false, portal = true)))
        // Not validated yet, Android still checking: connected, no flash of "no Internet"
        assertEquals(WifiStatus.CONNECTED, statusWith(online.copy(validated = false, settled = false)))
        assertEquals(WifiStatus.NO_INTERNET, statusWith(online.copy(validated = false)))
        val wrong = buildWifiList(listOf(scanned("Dom", 3)), listOf(saved(1, "Dom", wrong = true)), null, none).single()
        assertEquals(WifiStatus.WRONG_PASSWORD, wrong.status)
        val enterprise = buildWifiList(listOf(scanned("Firma", 3, WifiSecurity.EAP)), emptyList(), null, none).single()
        assertEquals(WifiStatus.UNSUPPORTED, enterprise.status)
    }

    @Test
    fun `saved networks out of range only in the saved list, the current one always`() {
        val saved = listOf(saved(1, "Dom"), saved(2, "Daleko"))
        val link = WifiLink(1, "Dom", -40, 3, 400, 5180, associated = true)
        assertEquals(listOf("Dom"), buildWifiList(emptyList(), saved, link, online).map { it.ssid })
        val all = buildWifiList(emptyList(), saved, link, online, withOutOfRange = true)
        assertEquals(WifiStatus.OUT_OF_RANGE, all.first { it.ssid == "Daleko" }.status)
        assertNull(all.first { it.ssid == "Daleko" }.signal)
    }

    @Test
    fun `passwords Android takes`() {
        assertEquals(PasswordProblem.SHORT, passwordProblem(WifiSecurity.PSK, "1234567"))
        assertNull(passwordProblem(WifiSecurity.SAE, "12345678"))
        assertEquals(PasswordProblem.LONG, passwordProblem(WifiSecurity.PSK, "x".repeat(64)))
        assertNull(passwordProblem(WifiSecurity.WEP, "abcde"))
    }

    @Test
    fun `security from a scan's capabilities`() {
        assertEquals(WifiSecurity.PSK, WifiSecurity.fromCapabilities("[WPA2-PSK-CCMP][RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.SAE, WifiSecurity.fromCapabilities("[RSN-SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.EAP, WifiSecurity.fromCapabilities("[WPA2-EAP-CCMP][ESS]"))
        assertEquals(WifiSecurity.OWE, WifiSecurity.fromCapabilities("[RSN-OWE-CCMP][ESS]"))
        assertEquals(WifiSecurity.WEP, WifiSecurity.fromCapabilities("[WEP][ESS]"))
        assertEquals(WifiSecurity.OPEN, WifiSecurity.fromCapabilities("[ESS]"))
    }

    @Test
    fun `a name may hold any character, NUL too (review)`() {
        val list = buildWifiList(
            scanned = listOf(scanned("abc\u0000def", 2), scanned("abc\u0000", 1), scanned("abc", 3)),
            saved = emptyList(),
            link = WifiLink(-1, "abc\u0000", -70, 1, 72, 2412, associated = true),
            connection = online,
        )
        assertEquals(listOf("abc\u0000", "abc", "abc\u0000def"), list.map { it.ssid })
        assertEquals(3, list.map { it.key }.toSet().size)
    }

    @Test
    fun bands() {
        assertEquals(Band.GHZ_2_4, bandOf(2437))
        assertEquals(Band.GHZ_5, bandOf(5180))
        assertEquals(Band.GHZ_6, bandOf(5955))
        assertNull(bandOf(60000))
    }
}
