package sh.hnet.watch.settings.security

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.state.settingState
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SwitchRow

/** The main list's value for Security (SPEC §3.1): "PIN" or "Brak blokady". */
@Composable
fun securityValue(app: SettingsApplication): String {
    val lock by app.security.state.collectAsStateWithLifecycle()
    return stringResource(if (lock.secure) R.string.label_pin else R.string.value_no_lock)
}

/** Whether locked notifications show their full content (`Secure`, SPEC §3.11); otherwise only the app's name. */
@Composable
private fun privateNotifications(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val on by settingState(Settings.Secure.getUriFor(SettingKeys.LOCK_SCREEN_PRIVATE_NOTIFICATIONS)) {
        Settings.Secure.getInt(resolver, SettingKeys.LOCK_SCREEN_PRIVATE_NOTIFICATIONS, 0) == 1
    }
    return on
}

/**
 * Security (SPEC §3.11, S21): without a PIN one row; with it, lock when taken off, changing the PIN (the current one first, then the new one twice) and what locked notifications show.
 */
@Composable
fun SecurityScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val lock by app.security.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { app.security.refresh() }
    val flow = rememberPinFlow(app)
    val hint = stringResource(flow.step.hint)
    val fullContent = privateNotifications()
    SettingsList(stringResource(R.string.title_security)) { spec ->
        item {
            NavRow(
                stringResource(R.string.label_screen_lock),
                spec,
                onClick = { go(Route.ScreenLock) },
                value = stringResource(if (lock.secure) R.string.label_pin else R.string.value_none),
                icon = R.drawable.ic_lock,
            )
        }
        if (lock.secure) {
            item {
                SwitchRow(
                    stringResource(R.string.label_lock_off_wrist),
                    lock.lockOffWrist,
                    app.security::setLockOffWrist,
                    spec,
                    value = stringResource(R.string.value_off_wrist),
                    labelLines = 2,
                )
            }
            item {
                NavRow(
                    stringResource(R.string.label_change_pin),
                    spec,
                    onClick = { flow.start(PinTask.CHANGE) {} },
                    modifier = Modifier.pinFlow(flow, hint),
                    icon = R.drawable.ic_pin,
                    enabled = !flow.busy,
                )
            }
            item {
                NavRow(
                    stringResource(R.string.label_notifications),
                    spec,
                    onClick = { go(Route.LockNotifications) },
                    value = stringResource(if (fullContent) R.string.value_full_content else R.string.value_app_name_only),
                )
            }
        }
    }
    PinFlowMessages(flow)
}

/**
 * Screen lock (SPEC §3.11): "Brak" or "PIN" ("Od 4 do 6 cyfr"). PIN sets one (the new PIN twice); "Brak" with a PIN set asks for it first and removes it. The row that acts hosts the keyboard; back to Security once done.
 */
@Composable
fun ScreenLockScreen(app: SettingsApplication, onDone: () -> Unit) {
    val lock by app.security.state.collectAsStateWithLifecycle()
    val flow = rememberPinFlow(app)
    val hint = stringResource(flow.step.hint)
    SettingsList(stringResource(R.string.label_screen_lock)) { spec ->
        item {
            RadioRow(
                stringResource(R.string.value_none),
                selected = !lock.secure,
                onSelect = { if (lock.secure && !flow.busy) flow.start(PinTask.REMOVE, onDone) },
                spec = spec,
                modifier = if (lock.secure) Modifier.pinFlow(flow, hint) else Modifier,
            )
        }
        item {
            RadioRow(
                stringResource(R.string.label_pin),
                selected = lock.secure,
                onSelect = { if (!lock.secure && !flow.busy) flow.start(PinTask.SET, onDone) },
                spec = spec,
                value = stringResource(R.string.value_pin_length),
                modifier = if (lock.secure) Modifier else Modifier.pinFlow(flow, hint),
            )
        }
    }
    PinFlowMessages(flow)
}

/** What locked notifications show (SPEC §3.11): the app's name only (the default) or the full content. */
@Composable
fun LockNotificationsScreen(onDone: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val fullContent = privateNotifications()
    fun set(full: Boolean) {
        Settings.Secure.putInt(resolver, SettingKeys.LOCK_SCREEN_PRIVATE_NOTIFICATIONS, if (full) 1 else 0)
        onDone()
    }
    SettingsList(stringResource(R.string.label_notifications)) { spec ->
        item { RadioRow(stringResource(R.string.value_app_name_only), !fullContent, { set(false) }, spec) }
        item { RadioRow(stringResource(R.string.value_full_content), fullContent, { set(true) }, spec) }
    }
}
