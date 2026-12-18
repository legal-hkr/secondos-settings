package sh.hnet.watch.settings.setup

import android.app.ActivityOptions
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
 * The first run's steps (LOGIKA-5a §2; bridge LOGIKA-1 §9a, watch SPEC §3.5): language, the phone, the PIN (or not), done – the phone sets the time and the zone. Without a phone, after the phone step: Wi-Fi, time zone, the date and time only when there is no network to set them, then the PIN. Pure, for tests.
 */
object SetupSteps {
    val FIRST: Route = Route.SetupLanguage

    /**
     * The step after [step]; [phone]: a phone is paired – from the phone step on, the steps the phone answers are left out, also when the pairing ended while one of them was showing; [online]: a network with the internet (the time then sets itself).
     */
    fun next(step: Route, phone: Boolean, online: Boolean): Route = when (step) {
        Route.SetupLanguage -> Route.SetupPhone
        Route.SetupPhone -> if (phone) Route.SetupPin else Route.SetupWifi
        Route.SetupWifi -> if (phone) Route.SetupPin else Route.SetupTimeZone
        Route.SetupTimeZone -> if (online || phone) Route.SetupPin else Route.SetupDateTime
        Route.SetupDateTime -> Route.SetupPin
        else -> Route.SetupDone
    }

    /**
     * The steps from the first to [step], as the back stack holds them ([phone] and [online] as now). A step that isn't on that path (a phone paired since it was kept): up to the phone step, never past a step not taken.
     */
    fun path(step: Route, phone: Boolean, online: Boolean): List<Route> {
        val path = mutableListOf(FIRST)
        while (path.last() != step && path.last() != Route.SetupDone) path += next(path.last(), phone, online)
        return if (path.last() == step) path else listOf(FIRST, Route.SetupPhone)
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
        "phone" to Route.SetupPhone,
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

    /** A phone is paired, as the bridge last said ([SetupActivity] follows it): the steps the phone answers are left out, also after a restart, when the bridge hasn't answered yet. */
    var withPhone: Boolean
        get() = prefs.getBoolean(KEY_PHONE, false)
        set(value) {
            prefs.edit { putBoolean(KEY_PHONE, value) }
        }

    /** Set up already (Provision or this first run ended earlier): an update without a data reset brings no first run. */
    val provisioned: Boolean
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVICE_PROVISIONED, 0) == 1 &&
            Settings.Secure.getInt(context.contentResolver, SettingKeys.USER_SETUP_COMPLETE, 0) == 1

    /** Ends the first run. [greet]: its steps were gone through now – the launcher greets; not for a watch that was set up already. */
    fun finish(greet: Boolean) {
        val resolver = context.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.DEVICE_PROVISIONED, 1)
        Settings.Secure.putInt(resolver, SettingKeys.USER_SETUP_COMPLETE, 1)
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, SetupActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        prefs.edit { clear() }
        // The home screen now: the launcher, which greets ("Witamy!", watch SPEC §3.6) on black over its face. The last step has faded to black: no transition between the two, so nothing flashes
        context.startActivityForUser(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_WELCOME, greet),
            ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle(),
        )
    }

    private companion object {
        const val KEY_STEP = "step"
        const val KEY_PHONE = "phone"

        /** The launcher's greeting after the first run (its `HomeActivity.EXTRA_WELCOME`). */
        const val EXTRA_WELCOME = "sh.hnet.watch.launcher.extra.WELCOME"
    }
}
