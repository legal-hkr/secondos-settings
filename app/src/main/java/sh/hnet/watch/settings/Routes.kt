package sh.hnet.watch.settings

import sh.hnet.watch.settings.notifications.VibrationKind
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
    data object Display : Route
    data object Brightness : Route
    data object BrightnessLevel : Route
    data object Timeout : Route
    data object FontSize : Route
    data object Vibration : Route
    data class VibrationStrength(val kind: VibrationKind) : Route
    data object Dnd : Route
    data class DndSchedule(val id: String) : Route
    data class DndScheduleTime(val id: String, val end: Boolean) : Route
    data object DndExceptions : Route
    data object AppNotifications : Route
    data class AppNotification(val packageName: String) : Route
    data object Battery : Route
    data object BatterySaver : Route
    data object BatterySaverLevel : Route
    data object BatteryUsage : Route
    data object System : Route
    data object Language : Route
    data object DateTime : Route
    data object Date : Route
    data object Time : Route
    data object TimeZoneRegions : Route
    data class TimeZoneCities(val region: String) : Route
    data object TimeFormat : Route
    data object Update : Route
}

/** Where an intent of Android's (SPEC §5, LOGIKA §11, §17) leads: a screen, or the keyboard's own options. */
sealed interface Destination {
    data class Screen(val route: Route) : Destination
    data object KeyboardOptions : Destination
}

/**
 * The screen for [action] (`android.settings.*`, SPEC §5): the built screens, the keyboard's options, and the main list for every other action until its screen exists (AOSP's Settings is gone, LOGIKA-1 §17). Developer options only while they are on. [packageName]: the app an app's notification settings are for, when installed (else the list of apps); [ruleId]: the Do not disturb schedule Android opens through its rule's configuration activity.
 */
fun destinationFor(action: String?, developerEnabled: Boolean, packageName: String? = null, ruleId: String? = null): Destination = when (action) {
    "android.settings.WIFI_SETTINGS", "android.settings.WIRELESS_SETTINGS" -> Destination.Screen(Route.Wifi)
    "android.settings.BLUETOOTH_SETTINGS" -> Destination.Screen(Route.Bluetooth)
    "android.settings.DISPLAY_SETTINGS" -> Destination.Screen(Route.Display)
    "android.settings.DATE_SETTINGS" -> Destination.Screen(Route.DateTime)
    "android.settings.LOCALE_SETTINGS" -> Destination.Screen(Route.Language)
    "android.settings.BATTERY_SAVER_SETTINGS" -> Destination.Screen(Route.BatterySaver)
    "android.settings.ZEN_MODE_PRIORITY_SETTINGS" -> Destination.Screen(Route.DndExceptions)
    ZEN_SCHEDULE_ACTION -> Destination.Screen(ruleId?.let(Route::DndSchedule) ?: Route.Dnd)
    "android.settings.APP_NOTIFICATION_SETTINGS", "android.settings.CHANNEL_NOTIFICATION_SETTINGS" ->
        Destination.Screen(packageName?.let(Route::AppNotification) ?: Route.AppNotifications)
    "android.settings.DEVICE_INFO_SETTINGS" -> Destination.Screen(Route.About)
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS" -> Destination.Screen(if (developerEnabled) Route.Developer else Route.Main)
    "android.settings.INPUT_METHOD_SETTINGS" -> Destination.KeyboardOptions
    else -> Destination.Screen(Route.Main)
}

/** The actions Settings answers (SPEC §5; LOGIKA-1 §17, LOGIKA-2 §3); the manifest lists the same. */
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
    ZEN_SCHEDULE_ACTION,
    "android.settings.APP_NOTIFICATION_SETTINGS",
    "android.settings.CHANNEL_NOTIFICATION_SETTINGS",
    "android.settings.DEVICE_INFO_SETTINGS",
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
)

/**
 * A Do not disturb schedule's page, by the action AOSP's own schedule page had, with the rule's id (`NotificationManager.EXTRA_AUTOMATIC_RULE_ID`). Settings is its schedules' configuration activity because Android 11 requires one (LOGIKA-2 §3); on the watch only Settings itself lists the rules, so nothing else opens it today.
 */
const val ZEN_SCHEDULE_ACTION = "android.settings.ZEN_MODE_SCHEDULE_RULE_SETTINGS"
