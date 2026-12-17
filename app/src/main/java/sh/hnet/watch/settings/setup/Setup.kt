package sh.hnet.watch.settings.setup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.edit
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.system.startActivityForUser

/**
 * The first run's steps without a phone (LOGIKA-5a §2): language, Wi-Fi, time zone, the date and time only when there is no network to set them, the PIN (or not), done. Pure, for tests.
 */
object SetupSteps {
    val FIRST: Route = Route.SetupLanguage

    /** The step after [step]; [online]: a network with the internet (the time then sets itself). */
    fun next(step: Route, online: Boolean): Route = when (step) {
        Route.SetupLanguage -> Route.SetupWifi
        Route.SetupWifi -> Route.SetupTimeZone
        Route.SetupTimeZone -> if (online) Route.SetupPin else Route.SetupDateTime
        Route.SetupDateTime -> Route.SetupPin
        else -> Route.SetupDone
    }

    /** The steps from the first to [step], as the back stack holds them ([online] as when they were taken). */
    fun path(step: Route, online: Boolean): List<Route> {
        val path = mutableListOf(FIRST)
        while (path.last() != step && path.last() != Route.SetupDone) path += next(path.last(), online)
        return path
    }

    /** A step's name, kept so a restart (the language recreates the activity, a power-off) comes back to it. */
    fun nameOf(step: Route): String? = STEPS.entries.firstOrNull { it.value == step }?.key

    fun stepNamed(name: String?): Route? = STEPS[name]

    /** The time zone the language suggests (D38 A): only where the language means one zone. */
    fun suggestedZone(language: String): String? = when (language) {
        "pl" -> "Europe/Warsaw"
        else -> null
    }

    private val STEPS = mapOf(
        "language" to Route.SetupLanguage,
        "wifi" to Route.SetupWifi,
        "time_zone" to Route.SetupTimeZone,
        "date_time" to Route.SetupDateTime,
        "pin" to Route.SetupPin,
        "done" to Route.SetupDone,
    )
}

/**
 * The first run's state on the watch (LOGIKA-5a §2): the step reached, and the end – as AOSP's Provision ends: the device provisioned and the user's setup complete (`Global.DEVICE_PROVISIONED`, `Secure.USER_SETUP_COMPLETE`), the setup activity switched off, so the launcher is the home screen. A data reset switches it on again.
 */
class SetupState(private val context: Context) {
    private val prefs = context.getSharedPreferences("setup", Context.MODE_PRIVATE)

    var step: Route?
        get() = SetupSteps.stepNamed(prefs.getString(KEY_STEP, null))
        set(value) {
            prefs.edit { putString(KEY_STEP, value?.let(SetupSteps::nameOf)) }
        }

    /** Set up already (Provision or this first run ended earlier): an update without a data reset brings no first run. */
    val provisioned: Boolean
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVICE_PROVISIONED, 0) == 1 &&
            Settings.Secure.getInt(context.contentResolver, SettingKeys.USER_SETUP_COMPLETE, 0) == 1

    fun finish() {
        val resolver = context.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.DEVICE_PROVISIONED, 1)
        Settings.Secure.putInt(resolver, SettingKeys.USER_SETUP_COMPLETE, 1)
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, SetupActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        prefs.edit { remove(KEY_STEP) }
        // The home screen now: the launcher
        context.startActivityForUser(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private companion object {
        const val KEY_STEP = "step"
    }
}
