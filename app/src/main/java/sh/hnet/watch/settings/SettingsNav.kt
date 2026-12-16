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
import sh.hnet.watch.settings.system.WifiSecurity
import sh.hnet.watch.settings.wifi.AddNetworkScreen
import sh.hnet.watch.settings.wifi.SavedNetworksScreen
import sh.hnet.watch.settings.wifi.SecurityPickerScreen
import sh.hnet.watch.settings.wifi.WifiConnectScreen
import sh.hnet.watch.settings.wifi.WifiDetailsScreen
import sh.hnet.watch.settings.wifi.WifiMacScreen
import sh.hnet.watch.settings.wifi.WifiScreen

/**
 * Settings' navigation (LOGIKA §2): Back is a swipe to the right. Deeper screens are Wear's swipe-dismissable scenes; the first one closes Settings with its own swipe, the app below showing through the translucent window (on Android 11 Wear's scenes leave the first screen to the platform, which has no swipe of its own, checked 15 Dec 2026).
 */
@Composable
fun SettingsNav(backStack: SnapshotStateList<Route>, app: SettingsApplication, onFinish: () -> Unit) {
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
                entry<Route.WifiConnect> { route -> Root(backStack, route, onFinish) { WifiConnectScreen(app, route.ssid, route.security, onConnected = { backTo(backStack, Route.Wifi, onFinish) }) } }
                entry<Route.WifiAdd> { Root(backStack, it, onFinish) { AddNetworkScreen(app, addSecurity, onSecurity = { go(Route.WifiAddSecurity) }, onConnected = { backTo(backStack, Route.Wifi, onFinish) }) } }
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
            },
        )
    }
}

/** The stack's first screen closes Settings with a swipe of its own; the others are left to Wear's scenes. */
@Composable
private fun Root(backStack: List<Route>, route: Route, onFinish: () -> Unit, content: @Composable () -> Unit) {
    if (backStack.firstOrNull() != route) {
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
