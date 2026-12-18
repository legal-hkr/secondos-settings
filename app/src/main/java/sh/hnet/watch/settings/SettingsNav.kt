package sh.hnet.watch.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.navigation3.rememberSwipeDismissableSceneStrategy
import sh.hnet.watch.settings.about.AboutScreen
import sh.hnet.watch.settings.access.BatteryOptimizationScreen
import sh.hnet.watch.settings.access.DndAccessScreen
import sh.hnet.watch.settings.access.ListenersScreen
import sh.hnet.watch.settings.access.OpAccessAppScreen
import sh.hnet.watch.settings.access.OpAccessScreen
import sh.hnet.watch.settings.access.SpecialAccessScreen
import sh.hnet.watch.settings.apps.AppScreen
import sh.hnet.watch.settings.apps.AppStorageScreen
import sh.hnet.watch.settings.apps.AppsScreen
import sh.hnet.watch.settings.apps.StorageScreen
import sh.hnet.watch.settings.location.LocationScreen
import sh.hnet.watch.settings.permissions.AppPermissionScreen
import sh.hnet.watch.settings.permissions.AppPermissionsScreen
import sh.hnet.watch.settings.permissions.PermissionAppsScreen
import sh.hnet.watch.settings.permissions.PermissionsScreen
import sh.hnet.watch.settings.system.Grant
import sh.hnet.watch.settings.battery.BatteryScreen
import sh.hnet.watch.settings.battery.BatterySaverLevelScreen
import sh.hnet.watch.settings.battery.BatterySaverScreen
import sh.hnet.watch.settings.battery.BatteryUsageScreen
import sh.hnet.watch.settings.display.BrightnessLevelScreen
import sh.hnet.watch.settings.display.BrightnessScreen
import sh.hnet.watch.settings.display.DisplayScreen
import sh.hnet.watch.settings.display.FontSizeScreen
import sh.hnet.watch.settings.display.TimeoutScreen
import sh.hnet.watch.settings.notifications.AppNotificationScreen
import sh.hnet.watch.settings.notifications.AppNotificationsScreen
import sh.hnet.watch.settings.notifications.DndScreen
import sh.hnet.watch.settings.notifications.ExceptionsScreen
import sh.hnet.watch.settings.notifications.ScheduleScreen
import sh.hnet.watch.settings.notifications.ScheduleTimeScreen
import sh.hnet.watch.settings.notifications.VibrationScreen
import sh.hnet.watch.settings.notifications.VibrationStrengthScreen
import sh.hnet.watch.settings.os.DateScreen
import sh.hnet.watch.settings.os.DateTimeScreen
import sh.hnet.watch.settings.os.LanguageScreen
import sh.hnet.watch.settings.os.SystemScreen
import sh.hnet.watch.settings.os.TimeFormatScreen
import sh.hnet.watch.settings.os.TimeScreen
import sh.hnet.watch.settings.os.TimeZoneCitiesScreen
import sh.hnet.watch.settings.os.TimeZoneRegionsScreen
import sh.hnet.watch.settings.os.UpdateScreen
import sh.hnet.watch.settings.about.AospLibrariesScreen
import sh.hnet.watch.settings.about.AospLibraryScreen
import sh.hnet.watch.settings.about.LicenseScreen
import sh.hnet.watch.settings.about.LicensesScreen
import sh.hnet.watch.settings.bluetooth.BluetoothDeviceScreen
import sh.hnet.watch.settings.bluetooth.BluetoothNewScreen
import sh.hnet.watch.settings.bluetooth.BluetoothScreen
import sh.hnet.watch.settings.developer.DeveloperScreen
import sh.hnet.watch.settings.developer.ScaleScreen
import sh.hnet.watch.settings.developer.WirelessPairScreen
import sh.hnet.watch.settings.developer.WirelessScreen
import sh.hnet.watch.settings.main.MainScreen
import sh.hnet.watch.settings.phone.PairingScreen
import sh.hnet.watch.settings.phone.PhoneScreen
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.wifi.AddNetworkScreen
import sh.hnet.watch.settings.wifi.SavedNetworksScreen
import sh.hnet.watch.settings.security.LockNotificationsScreen
import sh.hnet.watch.settings.setup.SetupDateTimeScreen
import sh.hnet.watch.settings.setup.SetupDoneScreen
import sh.hnet.watch.settings.setup.SetupFlow
import sh.hnet.watch.settings.setup.SetupLanguageScreen
import sh.hnet.watch.settings.setup.SetupPhoneScreen
import sh.hnet.watch.settings.setup.SetupPinScreen
import sh.hnet.watch.settings.setup.SetupTimeZoneScreen
import sh.hnet.watch.settings.security.ScreenLockScreen
import sh.hnet.watch.settings.security.SecurityScreen
import sh.hnet.watch.settings.wifi.SecurityPickerScreen
import sh.hnet.watch.settings.wifi.WifiConnectScreen
import sh.hnet.watch.settings.wifi.WifiDetailsScreen
import sh.hnet.watch.settings.wifi.WifiMacScreen
import sh.hnet.watch.settings.wifi.WifiScreen

/**
 * Settings' navigation (LOGIKA §2): Back is a swipe to the right. Deeper screens are Wear's swipe-dismissable scenes; the first one closes Settings with its own swipe, the app below showing through the translucent window (on Android 11 Wear's scenes leave the first screen to the platform, which has no swipe of its own, checked 15 Dec 2026).
 */
@Composable
fun SettingsNav(
    backStack: SnapshotStateList<Route>,
    app: SettingsApplication,
    onFinish: () -> Unit,
    onPermissionChanged: (Grant) -> Unit = {},
    rootDismissable: Boolean = true,
    setup: SetupFlow? = null,
) {
    // The first run has nothing to leave to: its first screen isn't swiped away (rootDismissable false)
    val rootFinish = if (rootDismissable) onFinish else null
    // The lists Wi-Fi's and the time zone's sub-screens return to: Settings' own, or the first run's step
    val wifiList = if (setup != null) Route.SetupWifi else Route.Wifi
    val zoneScreen = if (setup != null) Route.SetupTimeZone else Route.DateTime
    // The hidden network form's security: shared by the form and its picker, WPA2/WPA3 for every new form (SPEC §3.2.5)
    var addSecurity by remember { mutableStateOf(WifiSecurity.PSK) }
    fun go(route: Route) {
        if (route == Route.WifiAdd) addSecurity = WifiSecurity.PSK
        backStack.add(route)
    }
    fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) else onFinish()
    }
    AppScaffold {
        NavDisplay(
            backStack = backStack,
            onBack = { back() },
            sceneStrategies = listOf(rememberSwipeDismissableSceneStrategy()),
            entryProvider = entryProvider {
                entry<Route.Main> { Root(backStack, it, onFinish) { MainScreen(app, ::go) } }
                entry<Route.Wifi> { Root(backStack, it, onFinish) { WifiScreen(app, ::go) } }
                entry<Route.WifiConnect> { route -> Root(backStack, route, onFinish) { WifiConnectScreen(app, route.ssid, route.security, onConnected = { backTo(backStack, wifiList, onFinish) }) } }
                entry<Route.WifiAdd> { Root(backStack, it, onFinish) { AddNetworkScreen(app, addSecurity, onSecurity = { go(Route.WifiAddSecurity) }, onConnected = { backTo(backStack, wifiList, onFinish) }) } }
                entry<Route.WifiAddSecurity> { Root(backStack, it, onFinish) { SecurityPickerScreen(addSecurity) { chosen -> addSecurity = chosen; back() } } }
                entry<Route.WifiDetails> { route -> Root(backStack, route, onFinish) { WifiDetailsScreen(app, route.ssid, route.security, onMac = { go(Route.WifiMac(route.ssid, route.security)) }, onForgotten = { back() }) } }
                entry<Route.WifiMac> { route -> Root(backStack, route, onFinish) { WifiMacScreen(app, route.ssid, route.security) { back() } } }
                entry<Route.WifiSaved> { Root(backStack, it, onFinish) { SavedNetworksScreen(app, ::go) } }
                entry<Route.Bluetooth> { Root(backStack, it, onFinish) { BluetoothScreen(app, ::go) } }
                entry<Route.BluetoothNew> { Root(backStack, it, onFinish) { BluetoothNewScreen(app, onDone = { back() }) } }
                entry<Route.BluetoothDevice> { route -> Root(backStack, route, onFinish) { BluetoothDeviceScreen(app, route.address, onGone = { back() }) } }
                entry<Route.About> { Root(backStack, it, onFinish) { AboutScreen(app, ::go) } }
                entry<Route.Licenses> { Root(backStack, it, onFinish) { LicensesScreen(::go) } }
                entry<Route.License> { route -> Root(backStack, route, onFinish) { LicenseScreen(route.id) } }
                entry<Route.AospLibraries> { Root(backStack, it, onFinish) { AospLibrariesScreen(::go) } }
                entry<Route.AospLibrary> { route -> Root(backStack, route, onFinish) { AospLibraryScreen(route.name) } }
                entry<Route.Developer> { Root(backStack, it, onFinish) { DeveloperScreen(app, ::go, onOff = { backTo(backStack, Route.Main, onFinish) }) } }
                entry<Route.DeveloperScale> { route -> Root(backStack, route, onFinish) { ScaleScreen(app, route.setting) { back() } } }
                entry<Route.Wireless> { Root(backStack, it, onFinish) { WirelessScreen(app, ::go) } }
                entry<Route.WirelessPair> { Root(backStack, it, onFinish) { WirelessPairScreen(app, onDone = { back() }) } }
                entry<Route.Display> { Root(backStack, it, onFinish) { DisplayScreen(::go) } }
                entry<Route.Brightness> { Root(backStack, it, onFinish) { BrightnessScreen(::go) } }
                entry<Route.BrightnessLevel> { Root(backStack, it, onFinish) { BrightnessLevelScreen() } }
                entry<Route.Timeout> { Root(backStack, it, onFinish) { TimeoutScreen { back() } } }
                entry<Route.FontSize> { Root(backStack, it, onFinish) { FontSizeScreen() } }
                entry<Route.Vibration> { Root(backStack, it, onFinish) { VibrationScreen(app, ::go) } }
                entry<Route.VibrationStrength> { route -> Root(backStack, route, onFinish) { VibrationStrengthScreen(app, route.kind) { back() } } }
                entry<Route.Dnd> { Root(backStack, it, onFinish) { DndScreen(app, ::go) } }
                entry<Route.DndSchedule> { route -> Root(backStack, route, onFinish) { ScheduleScreen(app, route.id, ::go, onGone = { back() }) } }
                entry<Route.DndScheduleTime> { route -> Root(backStack, route, onFinish) { ScheduleTimeScreen(app, route.id, route.end) { back() } } }
                entry<Route.DndExceptions> { Root(backStack, it, onFinish) { ExceptionsScreen(app) } }
                entry<Route.AppNotifications> { Root(backStack, it, onFinish) { AppNotificationsScreen(app, ::go) } }
                entry<Route.AppNotification> { route -> Root(backStack, route, onFinish) { AppNotificationScreen(app, route.packageName) } }
                entry<Route.Battery> { Root(backStack, it, onFinish) { BatteryScreen(app, ::go) } }
                entry<Route.BatterySaver> { Root(backStack, it, onFinish) { BatterySaverScreen(app, ::go) } }
                entry<Route.BatterySaverLevel> { Root(backStack, it, onFinish) { BatterySaverLevelScreen { back() } } }
                entry<Route.BatteryUsage> { Root(backStack, it, onFinish) { BatteryUsageScreen(app, ::go) } }
                entry<Route.System> { Root(backStack, it, onFinish) { SystemScreen(app, ::go) } }
                entry<Route.Language> { Root(backStack, it, onFinish) { LanguageScreen(app) } }
                entry<Route.DateTime> { Root(backStack, it, onFinish) { DateTimeScreen(app, ::go) } }
                entry<Route.Phone> { Root(backStack, it, onFinish) { PhoneScreen(app, ::go) } }
                entry<Route.PhonePairing> { Root(backStack, it, onFinish) { PairingScreen(app, onDone = { back() }) } }
                entry<Route.Date> { Root(backStack, it, onFinish) { DateScreen(app) { back() } } }
                entry<Route.Time> { Root(backStack, it, onFinish) { TimeScreen(app) { back() } } }
                entry<Route.TimeZoneRegions> { Root(backStack, it, onFinish) { TimeZoneRegionsScreen(::go) } }
                entry<Route.TimeZoneCities> { route -> Root(backStack, route, onFinish) { TimeZoneCitiesScreen(app, route.region) { backTo(backStack, zoneScreen, onFinish) } } }
                entry<Route.TimeFormat> { Root(backStack, it, onFinish) { TimeFormatScreen(app) { back() } } }
                entry<Route.Update> { Root(backStack, it, onFinish) { UpdateScreen(app) } }
                entry<Route.Apps> { Root(backStack, it, onFinish) { AppsScreen(app, ::go) } }
                entry<Route.Storage> { Root(backStack, it, onFinish) { StorageScreen(app, ::go) } }
                entry<Route.AppInfo> { route -> Root(backStack, route, onFinish) { AppScreen(app, route.packageName, ::go, onGone = { back() }) } }
                entry<Route.AppStorage> { route -> Root(backStack, route, onFinish) { AppStorageScreen(app, route.packageName) } }
                entry<Route.Permissions> { Root(backStack, it, onFinish) { PermissionsScreen(app, ::go) } }
                entry<Route.PermissionApps> { route -> Root(backStack, route, onFinish) { PermissionAppsScreen(app, route.group, ::go) } }
                entry<Route.AppPermissions> { route -> Root(backStack, route, onFinish) { AppPermissionsScreen(app, route.packageName, ::go) } }
                entry<Route.AppPermission> { route -> Root(backStack, route, onFinish) { AppPermissionScreen(app, route.packageName, route.group, onPermissionChanged) } }
                entry<Route.SpecialAccess> { Root(backStack, it, onFinish) { SpecialAccessScreen(app, ::go) } }
                entry<Route.Listeners> { Root(backStack, it, onFinish) { ListenersScreen(app) } }
                entry<Route.DndAccess> { Root(backStack, it, onFinish) { DndAccessScreen(app) } }
                entry<Route.BatteryOptimization> { Root(backStack, it, onFinish) { BatteryOptimizationScreen(app) } }
                entry<Route.OpAccessApps> { route -> Root(backStack, route, onFinish) { OpAccessScreen(app, route.access) } }
                entry<Route.OpAccessApp> { route -> Root(backStack, route, onFinish) { OpAccessAppScreen(app, route.access, route.packageName) } }
                entry<Route.Location> { Root(backStack, it, onFinish) { LocationScreen(app, ::go) } }
                if (setup != null) {
                    // Only from the step on top: a second tap during the transition doesn't push the next step twice (review)
                    fun next(step: Route) {
                        if (backStack.lastOrNull() == step) go(setup.next(step))
                    }
                    entry<Route.SetupLanguage> { Root(backStack, it, rootFinish) { SetupLanguageScreen(app) { next(it) } } }
                    entry<Route.SetupPhone> { Root(backStack, it, rootFinish) { SetupPhoneScreen(app) { next(it) } } }
                    entry<Route.SetupWifi> { Root(backStack, it, rootFinish) { WifiScreen(app, ::go, onNext = { next(it) }) } }
                    entry<Route.SetupTimeZone> { Root(backStack, it, rootFinish) { SetupTimeZoneScreen(::go) { next(it) } } }
                    entry<Route.SetupDateTime> { Root(backStack, it, rootFinish) { SetupDateTimeScreen(::go) { next(it) } } }
                    entry<Route.SetupPin> { Root(backStack, it, rootFinish) { SetupPinScreen(app) { next(it) } } }
                    entry<Route.SetupDone> { Root(backStack, it, rootFinish) { SetupDoneScreen(app, setup.finish) } }
                }
                entry<Route.Security> { Root(backStack, it, onFinish) { SecurityScreen(app, ::go) } }
                entry<Route.ScreenLock> { Root(backStack, it, onFinish) { ScreenLockScreen(app) { back() } } }
                entry<Route.LockNotifications> { Root(backStack, it, onFinish) { LockNotificationsScreen { back() } } }
            },
        )
    }
}

/** The stack's first screen closes Settings with a swipe of its own; the others are left to Wear's scenes. */
@Composable
private fun Root(backStack: List<Route>, route: Route, onFinish: (() -> Unit)?, content: @Composable () -> Unit) {
    if (backStack.firstOrNull() != route || onFinish == null) {
        content()
        return
    }
    SwipeToDismissBox(onDismissed = onFinish) { isBackground ->
        // Behind the first screen while it's swiped away: the app below, through the translucent window
        if (!isBackground) content()
    }
}

/** Back to [route] when it is on the stack (the main list after developer options turned off, the Wi-Fi list after connecting); else Settings closes (it was opened for that screen). */
private fun backTo(backStack: SnapshotStateList<Route>, route: Route, onFinish: () -> Unit) {
    val index = backStack.indexOf(route)
    if (index < 0) {
        onFinish()
        return
    }
    while (backStack.lastIndex > index) backStack.removeAt(backStack.lastIndex)
}
