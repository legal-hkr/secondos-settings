package sh.hnet.watch.settings

import sh.hnet.watch.settings.notifications.VibrationKind
import sh.hnet.watch.settings.system.OpAccess
import sh.hnet.watch.settings.system.WifiSecurity

/** Settings' screens (SPEC §3): the back stack's keys. */
sealed interface Route {
    data object Main : Route
    data object Phone : Route
    data object PhonePairing : Route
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
    data object Apps : Route
    data object Storage : Route
    data class AppInfo(val packageName: String) : Route
    data class AppStorage(val packageName: String) : Route
    data object Permissions : Route
    data class PermissionApps(val group: String) : Route
    data class AppPermissions(val packageName: String) : Route
    data class AppPermission(val packageName: String, val group: String) : Route
    data object SpecialAccess : Route
    data object Listeners : Route
    data object DndAccess : Route
    data object BatteryOptimization : Route
    data class OpAccessApps(val access: OpAccess) : Route
    data class OpAccessApp(val access: OpAccess, val packageName: String) : Route
    data object Location : Route
    data object Security : Route
    data object ScreenLock : Route
    data object LockNotifications : Route

    // The first run (LOGIKA-5a), in SetupActivity
    data object SetupLanguage : Route
    data object SetupPhone : Route
    data object SetupWifi : Route
    data object SetupTimeZone : Route
    data object SetupDateTime : Route
    data object SetupPin : Route
    data object SetupDone : Route
}

/** Where an intent of Android's (SPEC §5, LOGIKA §11, §17) leads: a screen, or the keyboard's own options. */
sealed interface Destination {
    data class Screen(val route: Route) : Destination
    data object KeyboardOptions : Destination
}

/**
 * The screen for [action] (`android.settings.*`, SPEC §5, LOGIKA-3 §9): the built screens, the keyboard's options, and the main list for every other action. Developer options only while they are on. [packageName]: the app the intent is about when installed (its `package:` data or extra), else the list it belongs to; [ruleId]: the Do not disturb schedule; [group]: the permission group of a permission page.
 */
fun destinationFor(action: String?, developerEnabled: Boolean, packageName: String? = null, ruleId: String? = null, group: String? = null): Destination = when (action) {
    "android.settings.WIFI_SETTINGS", "android.settings.WIRELESS_SETTINGS" -> Destination.Screen(Route.Wifi)
    "android.settings.BLUETOOTH_SETTINGS" -> Destination.Screen(Route.Bluetooth)
    "android.settings.DISPLAY_SETTINGS" -> Destination.Screen(Route.Display)
    "android.settings.DATE_SETTINGS" -> Destination.Screen(Route.DateTime)
    "android.settings.LOCALE_SETTINGS" -> Destination.Screen(Route.Language)
    "android.settings.BATTERY_SAVER_SETTINGS", BATTERY_SAVER_SCHEDULE_ACTION -> Destination.Screen(Route.BatterySaver)
    "android.intent.action.POWER_USAGE_SUMMARY" -> Destination.Screen(Route.Battery)
    "android.settings.ZEN_MODE_PRIORITY_SETTINGS" -> Destination.Screen(Route.DndExceptions)
    ZEN_SCHEDULE_ACTION -> Destination.Screen(ruleId?.let(Route::DndSchedule) ?: Route.Dnd)
    "android.settings.APP_NOTIFICATION_SETTINGS", "android.settings.CHANNEL_NOTIFICATION_SETTINGS" ->
        Destination.Screen(packageName?.let(Route::AppNotification) ?: Route.AppNotifications)
    "android.settings.DEVICE_INFO_SETTINGS" -> Destination.Screen(Route.About)
    // The watch's own: the health app's "Telefon" row opens the page with the switch it tells of
    PHONE_ACTION -> Destination.Screen(Route.Phone)
    // The watch's own: the launcher's brightness button, with automatic brightness, opens the page with its switch
    BRIGHTNESS_ACTION -> Destination.Screen(Route.Brightness)
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS" -> Destination.Screen(if (developerEnabled) Route.Developer else Route.Main)
    "android.settings.INPUT_METHOD_SETTINGS" -> Destination.KeyboardOptions
    "android.settings.LOCATION_SOURCE_SETTINGS" -> Destination.Screen(Route.Location)
    "android.settings.SECURITY_SETTINGS" -> Destination.Screen(Route.Security)
    "android.settings.APPLICATION_SETTINGS", "android.settings.MANAGE_APPLICATIONS_SETTINGS", "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS" -> Destination.Screen(Route.Apps)
    "android.settings.APPLICATION_DETAILS_SETTINGS" -> Destination.Screen(packageName?.let(Route::AppInfo) ?: Route.Apps)
    "android.settings.INTERNAL_STORAGE_SETTINGS", "android.settings.MEMORY_CARD_SETTINGS", "android.intent.action.MANAGE_PACKAGE_STORAGE" -> Destination.Screen(Route.Storage)
    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS" -> Destination.Screen(Route.Listeners)
    "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS", "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS" -> Destination.Screen(Route.DndAccess)
    "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS" -> Destination.Screen(Route.BatteryOptimization)
    // Android 11 opens the list for overlays even with a package (AOSP's OverlaySettingsActivity)
    "android.settings.action.MANAGE_OVERLAY_PERMISSION" -> Destination.Screen(Route.OpAccessApps(OpAccess.OVERLAY))
    "android.settings.action.MANAGE_WRITE_SETTINGS" -> access(OpAccess.WRITE_SETTINGS, packageName)
    "android.settings.USAGE_ACCESS_SETTINGS" -> access(OpAccess.USAGE, packageName)
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES" -> access(OpAccess.INSTALL, packageName)
    "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION", "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION" -> access(OpAccess.ALL_FILES, packageName)
    "android.intent.action.MANAGE_APP_PERMISSIONS", "android.intent.action.AUTO_REVOKE_PERMISSIONS" -> Destination.Screen(packageName?.let(Route::AppPermissions) ?: Route.Permissions)
    "android.intent.action.MANAGE_APP_PERMISSION" -> Destination.Screen(
        when {
            packageName != null && group != null -> Route.AppPermission(packageName, group)
            packageName != null -> Route.AppPermissions(packageName)
            else -> Route.Permissions
        },
    )
    "android.intent.action.MANAGE_PERMISSION_APPS" -> Destination.Screen(group?.let(Route::PermissionApps) ?: Route.Permissions)
    else -> Destination.Screen(Route.Main)
}

private fun access(access: OpAccess, packageName: String?) = Destination.Screen(packageName?.let { Route.OpAccessApp(access, it) } ?: Route.OpAccessApps(access))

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
    "android.settings.SECURITY_SETTINGS",
    "android.settings.APPLICATION_SETTINGS",
    "android.settings.MANAGE_APPLICATIONS_SETTINGS",
    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS",
    "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS",
    "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS",
    "android.settings.action.MANAGE_WRITE_SETTINGS",
    "android.settings.action.MANAGE_OVERLAY_PERMISSION",
    "android.settings.USAGE_ACCESS_SETTINGS",
    "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS",
    "android.settings.BATTERY_SAVER_SETTINGS",
    "android.intent.action.POWER_USAGE_SUMMARY",
    "android.settings.ZEN_MODE_PRIORITY_SETTINGS",
    ZEN_SCHEDULE_ACTION,
    "android.settings.APP_NOTIFICATION_SETTINGS",
    "android.settings.CHANNEL_NOTIFICATION_SETTINGS",
    "android.settings.DEVICE_INFO_SETTINGS",
    "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
    "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS",
    "android.settings.INTERNAL_STORAGE_SETTINGS",
    "android.settings.MEMORY_CARD_SETTINGS",
    "android.intent.action.MANAGE_PACKAGE_STORAGE",
    "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS",
    "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION",
    BATTERY_SAVER_SCHEDULE_ACTION,
)

/**
 * The actions of one app's page that other apps start for a result (LOGIKA-3 §9): `AppAccessActivity` answers them, not the single-task `SettingsActivity` (a caller waiting for a result would get "cancelled" at once). With `package:` data, or for the permission pages the package as an extra; the manifest lists the same.
 */
val APP_ACCESS_ACTIONS = listOf(
    "android.settings.APPLICATION_DETAILS_SETTINGS",
    "android.settings.action.MANAGE_WRITE_SETTINGS",
    "android.settings.USAGE_ACCESS_SETTINGS",
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
    "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
    "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS",
    "android.intent.action.MANAGE_APP_PERMISSIONS",
    "android.intent.action.MANAGE_APP_PERMISSION",
    "android.intent.action.MANAGE_PERMISSION_APPS",
    "android.intent.action.AUTO_REVOKE_PERMISSIONS",
)

/** SystemUI's battery saver notification asks for the schedule by this action of AOSP's Settings (`PowerNotificationWarnings`). */
const val BATTERY_SAVER_SCHEDULE_ACTION = "com.android.settings.BATTERY_SAVER_SCHEDULE_SETTINGS"

/**
 * A Do not disturb schedule's page, by the action AOSP's own schedule page had, with the rule's id (`NotificationManager.EXTRA_AUTOMATIC_RULE_ID`). Settings' schedules are Android's own rules (system uid, LOGIKA-3 §0), so on the watch only Settings itself lists them and nothing else opens it today.
 */
const val ZEN_SCHEDULE_ACTION = "android.settings.ZEN_MODE_SCHEDULE_RULE_SETTINGS"

/** Opens the page "Telefon": for the watch's other apps (the health app's row of what was sent to the phone). */
const val PHONE_ACTION = "sh.hnet.watch.settings.action.PHONE"

/**
 * Opens the page "Jasność": for the launcher's quick settings, whose brightness button has no level to set while
 * brightness is automatic and leads to the switch instead.
 */
const val BRIGHTNESS_ACTION = "sh.hnet.watch.settings.action.BRIGHTNESS"
