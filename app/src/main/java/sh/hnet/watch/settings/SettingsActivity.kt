package sh.hnet.watch.settings

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * Settings (SPEC §3): one task, Navigation 3 over [backStack]. Opened from the launcher or the app list it starts at the main list; opened by an app for a screen, that screen is the root and Back returns to the app (SPEC §3, §5).
 */
class SettingsActivity : ComponentActivity() {
    // Kept across a configuration change (the language, the font scale: SPEC §3.3, §3.8 keep the screen)
    private val backStack get() = viewModels<Navigation>().value.backStack

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (backStack.isEmpty() && !open(intent, fresh = true)) return
        val app = application as SettingsApplication
        // Every Settings screen hides other apps' overlays, as AOSP's (`HideNonSystemOverlayMixin`): no switch can be tapjacked
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                SettingsNav(backStack = backStack, app = app, onFinish = ::finish)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent, fresh = false)
    }

    /** The stack for [intent]: its screen alone. The keyboard's options open on their own; a [fresh] Settings then closes (false), a running one stays as it was. */
    private fun open(intent: Intent, fresh: Boolean): Boolean {
        val developer = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
        val packageName = intent.getStringExtra(Settings.EXTRA_APP_PACKAGE)?.takeIf(::installed)
        when (val destination = destinationFor(intent.action, developer, packageName, intent.getStringExtra(NotificationManager.EXTRA_AUTOMATIC_RULE_ID))) {
            is Destination.Screen -> {
                backStack.clear()
                backStack.add(destination.route)
                return true
            }
            Destination.KeyboardOptions -> {
                openKeyboardOptions(this)
                if (fresh) finish()
                return !fresh
            }
        }
    }

    private fun installed(packageName: String): Boolean = try {
        packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/** Settings' back stack, kept while the activity is recreated for a configuration change. */
class Navigation : ViewModel() {
    val backStack = mutableStateListOf<Route>()
}

/**
 * The launcher's options (SPEC §3.1 "Ekran główny", launcher LOGIKA §21): its own activity, in Settings' task, so Back
 * and the swipe return here – not in a new task, which would take the home's. False when it can't be opened.
 */
fun openLauncherOptions(context: Context): Boolean = try {
    // The launcher only: no other app answers this action in its place (review)
    context.startActivity(Intent(LAUNCHER_OPTIONS_ACTION).setPackage(LAUNCHER_PACKAGE))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private const val LAUNCHER_OPTIONS_ACTION = "sh.hnet.watch.launcher.action.OPTIONS"
internal const val LAUNCHER_PACKAGE = "sh.hnet.watch.launcher"

/**
 * The keyboard's options: the settings activity the system's input method declares (`android:settingsActivity`, owner's D8). False when there is none or it can't be opened.
 */
fun openKeyboardOptions(context: Context): Boolean {
    val input = context.getSystemService(InputMethodManager::class.java)
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    val methods = input.enabledInputMethodList
    val method = methods.firstOrNull { it.id == current } ?: methods.firstOrNull() ?: return false
    val activity = method.settingsActivity ?: return false
    return try {
        context.startActivity(Intent(Intent.ACTION_MAIN).setClassName(method.packageName, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
