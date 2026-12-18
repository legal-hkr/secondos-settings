package sh.hnet.watch.settings.setup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import sh.hnet.watch.settings.Navigation
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.SettingsNav
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * The first run (LOGIKA-5a, SPEC §4 S24; with a phone: watch SPEC §3.5), in place of AOSP's Provision: the home screen on new data – `HOME` and `SETUP_WIZARD` at priority 1, above the launcher – until its last step switches it off ([SetupState.finish]). Settings' own screens for the language, the phone, Wi-Fi, the time zone, the date and time and the PIN, on one back stack (Back is a step back; there is nothing to leave to before the first one). The step reached is kept, so a restart comes back to it.
 */
class SetupActivity : ComponentActivity() {
    private val backStack get() = viewModels<Navigation>().value.backStack

    /** Once: "Gotowe" ends both by its timer and at a tap (review: a second home intent opened the launcher's app list). */
    private fun complete() {
        if (isFinishing) return
        SetupState(this).finish(greet = true)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        val state = SetupState(this)
        if (state.provisioned) {
            // A watch set up before this first run existed (an update without a data reset, review): it steps aside at
            // once, as a setup wizard does – also when power was lost after "Gotowe" before Android saved its state
            state.finish(greet = false)
            finish()
            return
        }
        if (backStack.isEmpty()) {
            val step = state.step ?: SetupSteps.FIRST
            // Only the date and time step is reached offline: the path to the others is the online one
            backStack.addAll(SetupSteps.path(step, state.withPhone, online = step != Route.SetupDateTime))
        }
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                // Whether a phone is paired is the bridge's to say, not the phone step's: a pairing may end after that step was left ("Bez telefonu" as a phone began to connect) or just before power was lost. Paired, the watch's Wi-Fi goes off (owner, 17–18 Dec 2026: a smaller attack surface and less battery – the phone is the watch's way out), once
                LaunchedEffect(Unit) {
                    app.phone.state.collect { phone ->
                        if (phone.available && phone.paired != state.withPhone) {
                            state.withPhone = phone.paired
                            if (phone.paired) app.wifi.setEnabled(false)
                        }
                    }
                }
                LaunchedEffect(Unit) {
                    snapshotFlow { backStack.lastOrNull() }.collect { top -> if (top != null && SetupSteps.nameOf(top) != null) state.step = top }
                }
                SettingsNav(
                    backStack = backStack,
                    app = app,
                    onFinish = {},
                    rootDismissable = false,
                    setup = SetupFlow(next = { step -> SetupSteps.next(step, state.withPhone, online(this)) }, finish = ::complete),
                )
            }
        }
    }
}

/** What the first run's steps need from the navigation: the step after one, and the end. */
class SetupFlow(val next: (Route) -> Route, val finish: () -> Unit)

/** A network with the internet now (Android validated it): the time sets itself. */
private fun online(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}
