package sh.hnet.watch.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateListOf
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * Settings (SPEC §3): one task, Navigation 3 over [backStack]. Opened from the launcher or the app list it starts at the main list; opened by an app for a screen, that screen is the root and Back returns to the app (SPEC §3, §5).
 */
class SettingsActivity : ComponentActivity() {
    private val backStack = mutableStateListOf<Route>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!open(intent, fresh = true)) return
        val app = application as SettingsApplication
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
        when (val destination = destinationFor(intent.action, developer)) {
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
}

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
