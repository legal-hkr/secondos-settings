package sh.hnet.watch.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.watch.settings.about.BuildTaps
import sh.hnet.watch.settings.about.parseDependencies
import sh.hnet.watch.settings.bluetooth.cleanName
import sh.hnet.watch.settings.bluetooth.groupDigits
import sh.hnet.watch.settings.dialogs.shortFingerprint
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.wifi.WifiConnectActivity

class SettingsTest {
    @Test
    fun `the built screens, the keyboard's options, the main list for the rest`() {
        assertEquals(Destination.Screen(Route.Wifi), destinationFor("android.settings.WIFI_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Wifi), destinationFor("android.settings.WIRELESS_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Bluetooth), destinationFor("android.settings.BLUETOOTH_SETTINGS", false))
        // The watch's own action for the page "Telefon" (the health app's row)
        assertEquals(Destination.Screen(Route.Phone), destinationFor("sh.hnet.watch.settings.action.PHONE", false))
        assertEquals(Destination.Screen(Route.Brightness), destinationFor("sh.hnet.watch.settings.action.BRIGHTNESS", false))
        assertEquals(Destination.Screen(Route.About), destinationFor("android.settings.DEVICE_INFO_SETTINGS", false))
        assertEquals(Destination.KeyboardOptions, destinationFor("android.settings.INPUT_METHOD_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Main), destinationFor("android.settings.APPLICATION_DEVELOPMENT_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Developer), destinationFor("android.settings.APPLICATION_DEVELOPMENT_SETTINGS", true))
        assertEquals(Destination.Screen(Route.DateTime), destinationFor("android.settings.DATE_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Display), destinationFor("android.settings.DISPLAY_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Language), destinationFor("android.settings.LOCALE_SETTINGS", false))
        assertEquals(Destination.Screen(Route.BatterySaver), destinationFor("android.settings.BATTERY_SAVER_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Battery), destinationFor("android.intent.action.POWER_USAGE_SUMMARY", false))
        assertEquals(Destination.Screen(Route.DndExceptions), destinationFor("android.settings.ZEN_MODE_PRIORITY_SETTINGS", false))
        assertEquals(Destination.Screen(Route.DndSchedule("rule")), destinationFor(ZEN_SCHEDULE_ACTION, false, ruleId = "rule"))
        assertEquals(Destination.Screen(Route.Dnd), destinationFor(ZEN_SCHEDULE_ACTION, false))
        assertEquals(Destination.Screen(Route.AppNotification("org.example")), destinationFor("android.settings.APP_NOTIFICATION_SETTINGS", false, packageName = "org.example"))
        assertEquals(Destination.Screen(Route.AppNotifications), destinationFor("android.settings.CHANNEL_NOTIFICATION_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Location), destinationFor("android.settings.LOCATION_SOURCE_SETTINGS", false))
        assertEquals(Destination.Screen(Route.Main), destinationFor("android.intent.action.MAIN", false))
    }

    @Test
    fun `the manifest answers every action of SPEC §5`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        SETTINGS_ACTIONS.forEach { assertTrue(it, "<action android:name=\"$it\" />" in manifest) }
    }

    @Test
    fun `seven taps, each within 3 s`() {
        val taps = BuildTaps()
        assertFalse((0 until 6).any { taps.tap(it * 1000L) })
        // A pause longer than 3 s starts over
        assertFalse(taps.tap(10_000))
        assertFalse((1 until 6).any { taps.tap(10_000L + it * 2000) })
        assertTrue(taps.tap(10_000L + 6 * 2000))
    }

    @Test
    fun `codes, fingerprints, names`() {
        assertEquals("482 913", groupDigits("482913"))
        assertEquals("3F:9A:…:C2", shortFingerprint("3F:9A:11:22:33:C2"))
        assertEquals("Zegarek Huberta", cleanName("  Zegarek Huberta "))
        assertEquals(null, cleanName("   "))
        assertEquals(30, cleanName("x".repeat(40))?.length)
    }

    @Test
    fun `the launcher's security types`() {
        assertEquals(WifiSecurity.PSK, WifiConnectActivity.securityOf(2))
        assertEquals(WifiSecurity.SAE, WifiConnectActivity.securityOf(4))
        assertEquals(null, WifiConnectActivity.securityOf(3))
    }

    @Test
    fun `dependencies from AboutLibraries' list`() {
        val json = """{"libraries":[{"uniqueId":"androidx.core:core","name":"Core","licenses":["Apache-2.0"]},{"uniqueId":"x:y","licenses":[]}],"licenses":{"Apache-2.0":{"name":"Apache License 2.0","content":"Text"}}}"""
        val list = parseDependencies(json)
        assertEquals("Core", list[0].name)
        assertEquals("Apache-2.0", list[0].licenseId)
        assertEquals("Apache License 2.0", list[0].licenseName)
        assertEquals("Text", list[0].licenseText)
        assertEquals("x:y", list[1].name)
    }
}

class ListPaddingTest {
    @Test
    fun `a full row rests inside the circle`() {
        // 208 dp screen, Wear M3's 5.2% side padding (10.8 dp), 52 dp rows: about 38 dp instead of 10% (21 dp)
        val bottom = sh.hnet.watch.settings.ui.fullRowBottomPadding(208f, 10.8f, 52f)
        org.junit.Assert.assertEquals(38.4f, bottom, 0.5f)
        // The row's lower end arc then touches the circle: centre (67.2, 104 − 38.4 − 26) from the middle, 78 + 26 = 104
        val dy = 104f - bottom - 26f
        org.junit.Assert.assertEquals(104f, kotlin.math.sqrt(67.2f * 67.2f + dy * dy) + 26f, 0.1f)
    }
}
