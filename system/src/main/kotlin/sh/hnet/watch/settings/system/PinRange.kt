package sh.hnet.watch.settings.system

/** The PIN's rules shared with SecondOS's keyguard (SPEC §3.11, LOGIKA-4 §4). Pure: no platform class, so tests load it. */
object PinRange {
    /** The PIN lengths SecondOS takes. */
    val LENGTHS = 4..6

    /**
     * The PIN's length in `LockSettingsService`'s own store: readable before the first unlock by platform apps only (SELinux on the `lock_settings` service), so SecondOS's keyguard can check a PIN after its last digit (D33 A). Android 11 keeps no readable length of its own. 0: unknown.
     */
    const val LENGTH_KEY = "sh.hnet.lockscreen.pin_length"

    /**
     * The credential the length belongs to: `LockSettingsService`'s synthetic password handle (`sp-handle`) when the PIN was set, which changes with every change of the credential. A PIN set another way (`adb shell locksettings`) leaves the two different, and the keyguard then doesn't trust the length (it would check at the wrong digit every time).
     */
    const val HANDLE_KEY = "sh.hnet.lockscreen.pin_sp_handle"
}
