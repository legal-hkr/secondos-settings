package sh.hnet.watch.settings.system

import android.os.Vibrator
import android.provider.Settings

/**
 * The settings Settings writes whose keys and values Android 11 keeps hidden (LOGIKA-2 §1): their names and values from the framework, checked by the compiler. Privileged apps may write them (`SettingsProvider`).
 */
object SettingKeys {
    /**
     * The always-on screen (`Secure`, 0/1): Android's own setting for it. The launcher's doze dream reads it, with the
     * default 0; Android's availability flag for it stays off on SecondOS, so SystemUI's always-on display for phones
     * stays out of it.
     */
    const val ALWAYS_ON = Settings.Secure.DOZE_ALWAYS_ON

    /** Automatic brightness's adjustment, −1 to 1 (`System`; `DisplayPowerController` follows it). */
    const val AUTO_BRIGHTNESS_ADJUSTMENT = Settings.System.SCREEN_AUTO_BRIGHTNESS_ADJ

    /** Vibration strengths (`System`) and their values (`Vibrator.VIBRATION_INTENSITY_*`: off, low, medium, high). */
    const val NOTIFICATION_VIBRATION = Settings.System.NOTIFICATION_VIBRATION_INTENSITY
    const val TOUCH_VIBRATION = Settings.System.HAPTIC_FEEDBACK_INTENSITY

    /** Touch feedback on or off (`System`): what Android 11's window manager checks (deprecated only from API 33, for vibration attributes). */
    const val TOUCH_FEEDBACK_ENABLED = Settings.System.HAPTIC_FEEDBACK_ENABLED
    const val INTENSITY_OFF = Vibrator.VIBRATION_INTENSITY_OFF
    const val INTENSITY_LOW = Vibrator.VIBRATION_INTENSITY_LOW
    const val INTENSITY_MEDIUM = Vibrator.VIBRATION_INTENSITY_MEDIUM
    const val INTENSITY_HIGH = Vibrator.VIBRATION_INTENSITY_HIGH

    /** Battery saver's automatic level (`Global`, %, 0 = never) and its turning off once charged (`Global`, 1/0). */
    const val SAVER_TRIGGER_LEVEL = Settings.Global.LOW_POWER_MODE_TRIGGER_LEVEL
    const val SAVER_OFF_WHEN_CHARGED = Settings.Global.LOW_POWER_MODE_STICKY_AUTO_DISABLE_ENABLED

    /** Locked notifications with full content, 1/0 (`Secure`, SPEC §3.11): otherwise as each app marks them (LOGIKA-4 D36). */
    const val LOCK_SCREEN_PRIVATE_NOTIFICATIONS = Settings.Secure.LOCK_SCREEN_ALLOW_PRIVATE_NOTIFICATIONS

    /**
     * The lock of a watch worn on the wrist (`Secure`, LOGIKA-4 §12): how long after the screen goes off the keyguard locks (ms; AOSP's default when unset is [LOCK_AFTER_TIMEOUT_DEFAULT]), and locking at once when trust ends, 1/0 (`TrustManagerService`).
     */
    const val LOCK_AFTER_TIMEOUT = Settings.Secure.LOCK_SCREEN_LOCK_AFTER_TIMEOUT
    const val LOCK_AFTER_TIMEOUT_DEFAULT = 5_000
    const val LOCK_WHEN_TRUST_LOST = Settings.Secure.LOCK_SCREEN_WHEN_TRUST_LOST

    /** The user went through the first run (`Secure`, 1/0): what AOSP's Provision sets, with `Global.DEVICE_PROVISIONED`. */
    const val USER_SETUP_COMPLETE = Settings.Secure.USER_SETUP_COMPLETE

    /** Show taps and pointer location (`System`, developer options). */
    const val SHOW_TOUCHES = Settings.System.SHOW_TOUCHES
    const val POINTER_LOCATION = Settings.System.POINTER_LOCATION
}
