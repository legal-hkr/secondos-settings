package sh.hnet.watch.settings.options

import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.battery.TRIGGER_LEVELS
import sh.hnet.watch.settings.bluetooth.cleanName
import sh.hnet.watch.settings.display.BRIGHTNESS_STEPS
import sh.hnet.watch.settings.display.BrightnessCurve
import sh.hnet.watch.settings.display.DEFAULT_TIMEOUT
import sh.hnet.watch.settings.display.FONT_SCALES
import sh.hnet.watch.settings.display.TIMEOUTS
import sh.hnet.watch.settings.display.brightnessCurve
import sh.hnet.watch.settings.display.fontStep
import sh.hnet.watch.settings.notifications.STRENGTHS
import sh.hnet.watch.settings.notifications.VibrationKind
import sh.hnet.watch.settings.notifications.setIntensity
import sh.hnet.watch.settings.os.LANGUAGES
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.system.WifiControl
import java.util.concurrent.ConcurrentHashMap

/** An option as [OptionsProvider] gives it: its key and the one value it has; the values it takes, when only some. */
class Option(
    val key: String,
    val bool: Boolean? = null,
    val number: Long? = null,
    val string: String? = null,
    val numbers: List<Long> = emptyList(),
    val strings: List<String> = emptyList(),
    val writable: Boolean = true,
    val available: Boolean = true,
)

/**
 * The options the phone can show and change (bridge LOGIKA-5), each read and written as its own screen does: the
 * same settings, the same steps and lists, the same system calls – a change from the phone is a change made here.
 * A value outside what the screen offers isn't written. Called on the provider's threads.
 */
class WatchOptions(private val app: SettingsApplication) {
    private val resolver = app.contentResolver
    private val curve by lazy { brightnessCurve() }
    private val power by lazy { app.getSystemService(PowerManager::class.java) }
    private val strengths: List<Int> by lazy {
        // A motor without amplitude control is on or off, as the screen's switch
        if (app.getSystemService(Vibrator::class.java)?.hasAmplitudeControl() == true) STRENGTHS else listOf(SettingKeys.INTENSITY_OFF, SettingKeys.INTENSITY_MEDIUM)
    }

    private val automaticBrightness get() = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    /** The language in use, as one of the watch's ([LANGUAGES]). */
    private val language get() = app.platform.language().let { current -> LANGUAGES.firstOrNull { it.first.language == current.language }?.first ?: current }

    /** What the watch tells of itself and never changes while it runs: read once (the serial number and the addresses are asked of other services). */
    private val constants = ConcurrentHashMap<String, String>()

    private fun constant(key: String, read: () -> String?): String? = constants[key] ?: try {
        read()?.takeIf { it.isNotEmpty() }?.also { constants[key] = it }
    } catch (e: RuntimeException) {
        // One value that can't be read doesn't take the others with it. The class only
        Log.w(TAG, "Not read: $key (${e.javaClass.simpleName})")
        null
    }

    fun all(): List<Option> = buildList {
        // Display (SPEC §3.3)
        add(Option(OptionsContract.BRIGHTNESS_AUTO, bool = automaticBrightness))
        val step = if (automaticBrightness) {
            BrightnessCurve.adjustmentStep(Settings.System.getFloat(resolver, SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT, 0f))
        } else {
            curve.step(Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 255))
        }
        add(Option(OptionsContract.BRIGHTNESS, number = step.toLong(), numbers = (1..BRIGHTNESS_STEPS).map { it.toLong() }))
        add(Option(OptionsContract.TIMEOUT, number = Settings.System.getInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_TIMEOUT).toLong(), numbers = TIMEOUTS.map { it.toLong() }))
        add(Option(OptionsContract.FONT_SIZE, number = fontStep(Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f)).toLong(), numbers = FONT_SCALES.indices.map { it.toLong() }))
        add(Option(OptionsContract.ALWAYS_ON, bool = Settings.Secure.getInt(resolver, SettingKeys.ALWAYS_ON, 0) == 1))
        // Vibration (SPEC §3.4)
        add(Option(OptionsContract.VIBRATION_NOTIFICATIONS, number = intensity(VibrationKind.NOTIFICATIONS), numbers = strengths.map { it.toLong() }))
        add(Option(OptionsContract.VIBRATION_TOUCH, number = intensity(VibrationKind.TOUCH), numbers = strengths.map { it.toLong() }))
        // Battery saver (SPEC §3.6)
        add(Option(OptionsContract.BATTERY_SAVER, bool = power.isPowerSaveMode))
        add(Option(OptionsContract.BATTERY_SAVER_AUTO, number = Settings.Global.getInt(resolver, SettingKeys.SAVER_TRIGGER_LEVEL, 0).toLong(), numbers = TRIGGER_LEVELS.map { it.toLong() }))
        add(Option(OptionsContract.BATTERY_SAVER_OFF_CHARGED, bool = Settings.Global.getInt(resolver, SettingKeys.SAVER_OFF_WHEN_CHARGED, 1) != 0))
        add(Option(OptionsContract.LOCATION, bool = app.location.enabled))
        // System (SPEC §3.8)
        add(Option(OptionsContract.LANGUAGE, string = language.toLanguageTag(), strings = LANGUAGES.map { it.first.toLanguageTag() }))
        add(Option(OptionsContract.TIME_FORMAT, string = Settings.System.getString(resolver, Settings.System.TIME_12_24).orEmpty(), strings = TIME_FORMATS))
        // About (SPEC §3.9): the name, and what the watch only tells
        // Android's device name, set with Bluetooth's (Bluetooth's alone when it was named elsewhere), as About
        val name = Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME).orEmpty().ifEmpty { app.platform.bluetoothName().orEmpty() }
        add(Option(OptionsContract.WATCH_NAME, string = name))
        fun told(key: String, read: () -> String?) = constant(key, read)?.let { add(Option(key, string = it, writable = false)) }
        // Which watch this is ([watchId]): not shown, for what the phone keeps by watch
        told(OptionsContract.ABOUT_ID) { watchId(app.platform.serial()) }
        told(OptionsContract.ABOUT_MODEL) { "${Build.MANUFACTURER} ${Build.MODEL}" }
        told(OptionsContract.ABOUT_SECONDOS) { app.platform.property("ro.secondos.version") }
        told(OptionsContract.ABOUT_ANDROID) { Build.VERSION.RELEASE }
        told(OptionsContract.ABOUT_SECURITY_PATCH) { Build.VERSION.SECURITY_PATCH }
        told(OptionsContract.ABOUT_BUILD) { Build.ID }
        told(OptionsContract.ABOUT_SERIAL) { app.platform.serial() }
        told(OptionsContract.ABOUT_WIFI_MAC) { WifiControl(app).deviceMac() }
        told(OptionsContract.ABOUT_BT_ADDRESS) { app.platform.bluetoothAddress() }
        // As it is at this moment: the phone counts on from when it heard
        add(Option(OptionsContract.ABOUT_UPTIME, number = SystemClock.elapsedRealtime(), writable = false))
        constant(OptionsContract.ABOUT_STORAGE) { app.platform.storageTotal().toString() }?.toLongOrNull()?.let { add(Option(OptionsContract.ABOUT_STORAGE, number = it, writable = false)) }
    }

    private fun intensity(kind: VibrationKind): Long {
        val value = Settings.System.getInt(resolver, kind.key, SettingKeys.INTENSITY_MEDIUM)
        // Where only on and off are offered, any strength is "on"
        return (if (value in strengths) value else SettingKeys.INTENSITY_MEDIUM).toLong()
    }

    /** Sets [key] to the one value given; false when the option isn't one of these, or doesn't take the value. */
    fun set(key: String, bool: Boolean?, number: Long?, string: String?): Boolean {
        // A number too large to be one of the steps is none of them
        val step = number?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        if (number != null && step == null) return false
        when (key) {
            OptionsContract.BRIGHTNESS_AUTO -> Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (bool ?: return false) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            OptionsContract.BRIGHTNESS -> {
                if (step == null || step !in 1..BRIGHTNESS_STEPS) return false
                if (automaticBrightness) {
                    Settings.System.putFloat(resolver, SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT, BrightnessCurve.adjustment(step))
                } else {
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, curve.value(step))
                }
            }
            OptionsContract.ALWAYS_ON -> Settings.Secure.putInt(resolver, SettingKeys.ALWAYS_ON, if (bool ?: return false) 1 else 0)
            OptionsContract.TIMEOUT -> Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, step?.takeIf { it in TIMEOUTS } ?: return false)
            OptionsContract.FONT_SIZE -> Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, FONT_SCALES.getOrNull(step ?: return false) ?: return false)
            OptionsContract.VIBRATION_NOTIFICATIONS -> setIntensity(app, VibrationKind.NOTIFICATIONS, step?.takeIf { it in strengths } ?: return false)
            OptionsContract.VIBRATION_TOUCH -> setIntensity(app, VibrationKind.TOUCH, step?.takeIf { it in strengths } ?: return false)
            OptionsContract.BATTERY_SAVER -> app.platform.setBatterySaver(bool ?: return false)
            OptionsContract.BATTERY_SAVER_AUTO -> Settings.Global.putInt(resolver, SettingKeys.SAVER_TRIGGER_LEVEL, step?.takeIf { it in TRIGGER_LEVELS } ?: return false)
            OptionsContract.BATTERY_SAVER_OFF_CHARGED -> Settings.Global.putInt(resolver, SettingKeys.SAVER_OFF_WHEN_CHARGED, if (bool ?: return false) 1 else 0)
            OptionsContract.LOCATION -> app.location.setEnabled(bool ?: return false)
            OptionsContract.LANGUAGE -> {
                val locale = LANGUAGES.firstOrNull { it.first.toLanguageTag() == string }?.first ?: return false
                if (locale.language != language.language) app.platform.setLanguage(locale)
            }
            OptionsContract.TIME_FORMAT -> app.platform.setTimeFormat((string?.takeIf { it in TIME_FORMATS } ?: return false).ifEmpty { null })
            OptionsContract.WATCH_NAME -> app.bluetooth.setName(string?.let(::cleanName) ?: return false)
            else -> return false
        }
        return true
    }

    /** What tells that one of [all] changed: these settings, and Android's broadcasts for what has no setting to follow. */
    val uris: List<Uri> = listOf(
        Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
        Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
        Settings.System.getUriFor(SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT),
        Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT),
        Settings.System.getUriFor(Settings.System.FONT_SCALE),
        Settings.Secure.getUriFor(SettingKeys.ALWAYS_ON),
        Settings.System.getUriFor(SettingKeys.NOTIFICATION_VIBRATION),
        Settings.System.getUriFor(SettingKeys.TOUCH_VIBRATION),
        Settings.System.getUriFor(Settings.System.TIME_12_24),
        Settings.Global.getUriFor(SettingKeys.SAVER_TRIGGER_LEVEL),
        Settings.Global.getUriFor(SettingKeys.SAVER_OFF_WHEN_CHARGED),
        Settings.Global.getUriFor(Settings.Global.DEVICE_NAME),
    )
    val actions: List<String> = listOf(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, LocationManager.MODE_CHANGED_ACTION, Intent.ACTION_LOCALE_CHANGED)

    /** The option's key only: a value could be the watch's name. */
    fun refused(key: String) {
        Log.w(TAG, "Option not set: $key")
    }

    private companion object {
        const val TAG = "WatchOptions"

        /** The language's own, 24-hour, 12-hour (`Settings.System.TIME_12_24`; none is the language's). */
        val TIME_FORMATS = listOf("", "24", "12")
    }
}
