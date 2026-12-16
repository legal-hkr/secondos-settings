package sh.hnet.watch.settings

import sh.hnet.watch.settings.system.WifiSecurity

/** Settings' screens (SPEC §3): the back stack's keys. */
sealed interface Route {
    data object Main : Route
    data object Wifi : Route
    data class WifiConnect(val ssid: String, val security: WifiSecurity) : Route
    data object WifiAdd : Route
    data object WifiAddSecurity : Route
    data class WifiDetails(val ssid: String, val security: WifiSecurity) : Route
    data class WifiMac(val ssid: String, val security: WifiSecurity) : Route
    data object WifiSaved : Route
    data object Bluetooth : Route
    data object BluetoothNew : Route
    data class BluetoothDevice(val address: String) : Route
    data object About : Route
    data object Licenses : Route
    data class License(val id: String) : Route
    data object AospLibraries : Route
    data class AospLibrary(val name: String) : Route
    data object Developer : Route
    data class DeveloperScale(val setting: String) : Route
    data object Wireless : Route
    data object WirelessPair : Route
}

/** Where an intent of Android's (SPEC §5, LOGIKA §11, §17) leads: a screen, or the keyboard's own options. */
sealed interface Destination {
    data class Screen(val route: Route) : Destination
    data object KeyboardOptions : Destination
}

/**
 * The screen for [action] (`android.settings.*`): stage 1's screens, the keyboard's options, and the main list for every other action of SPEC §5 until its screen exists (AOSP's Settings is gone, LOGIKA §17). Developer options only while they are on.
 */
fun destinationFor(action: String?, developerEnabled: Boolean): Destination = when (action) {
    "android.settings.WIFI_SETTINGS", "android.settings.WIRELESS_SETTINGS" -> Destination.Screen(Route.Wifi)
    "android.settings.BLUETOOTH_SETTINGS" -> Destination.Screen(Route.Bluetooth)
    "android.settings.DEVICE_INFO_SETTINGS" -> Destination.Screen(Route.About)
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS" -> Destination.Screen(if (developerEnabled) Route.Developer else Route.Main)
    "android.settings.INPUT_METHOD_SETTINGS" -> Destination.KeyboardOptions
    else -> Destination.Screen(Route.Main)
}

/** The actions Settings answers (SPEC §5), all of them from stage 1 (LOGIKA §17); the manifest lists the same. */
val SETTINGS_ACTIONS = listOf(
    "android.settings.SETTINGS",
    "android.settings.WIFI_SETTINGS",
    "android.settings.WIRELESS_SETTINGS",
    "android.settings.AIRPLANE_MODE_SETTINGS",
    "android.settings.BLUETOOTH_SETTINGS",
    "android.settings.DISPLAY_SETTINGS",
    "android.settings.DATE_SETTINGS",
    "android.settings.LOCALE_SETTINGS",
    "android.settings.INPUT_METHOD_SETTINGS",
    "android.settings.LOCATION_SOURCE_SETTINGS",
    "android.settings.APPLICATION_SETTINGS",
    "android.settings.MANAGE_APPLICATIONS_SETTINGS",
    "android.settings.NOTIFICATION_LISTENER_SETTINGS",
    "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS",
    "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS",
    "android.settings.action.MANAGE_WRITE_SETTINGS",
    "android.settings.action.MANAGE_OVERLAY_PERMISSION",
    "android.settings.USAGE_ACCESS_SETTINGS",
    "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS",
    "android.settings.BATTERY_SAVER_SETTINGS",
    "android.settings.ZEN_MODE_PRIORITY_SETTINGS",
    "android.settings.DEVICE_INFO_SETTINGS",
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
)
