package sh.hnet.watch.settings.options

/**
 * The watch's options for the phone link's bridge (`sh.hnet.watch.bridge`), behind the signature permission
 * `sh.hnet.watch.permission.OPTIONS` (bridge LOGIKA-5): the bridge passes them to the phone and the phone's changes
 * back. Settings is where each option is read and written – once, here – and the launcher gives its own the same
 * way (`sh.hnet.watch.launcher.options`). `call` only, no rows:
 *
 * - [METHOD_GET]: every option, a [Bundle][android.os.Bundle] each in [EXTRA_OPTIONS] – [KEY], and of [BOOL],
 *   [NUMBER], [STRING] the one it has; [NUMBERS] or [STRINGS] when only some values are taken; [WRITABLE] and
 *   [AVAILABLE] when false.
 * - [METHOD_SET]: the option named by the argument takes the value in the extras ([BOOL], [NUMBER] or [STRING]); one
 *   it can't take is left as it was.
 * - [METHOD_WATCH]: what tells that an option changed – the content addresses in [EXTRA_URIS] and the broadcasts in
 *   [EXTRA_ACTIONS]. The bridge follows them and reads the options again.
 *
 * The keys are the phone link's (`OptionKeys` in the bridge's protocol).
 */
object OptionsContract {
    const val AUTHORITY = "sh.hnet.watch.settings.options"
    const val METHOD_GET = "get"
    const val METHOD_SET = "set"
    const val METHOD_WATCH = "watch"
    const val EXTRA_OPTIONS = "options"
    const val EXTRA_URIS = "uris"
    const val EXTRA_ACTIONS = "actions"
    const val KEY = "key"
    const val BOOL = "bool"
    const val NUMBER = "number"
    const val STRING = "string"
    const val NUMBERS = "numbers"
    const val STRINGS = "strings"
    const val WRITABLE = "writable"
    const val AVAILABLE = "available"

    const val ALWAYS_ON = "always_on"
    const val BRIGHTNESS_AUTO = "display_brightness_auto"
    const val BRIGHTNESS = "display_brightness"
    const val TIMEOUT = "display_timeout"
    const val FONT_SIZE = "display_font_size"
    const val VIBRATION_NOTIFICATIONS = "vibration_notifications"
    const val VIBRATION_TOUCH = "vibration_touch"
    const val BATTERY_SAVER = "battery_saver"
    const val BATTERY_SAVER_AUTO = "battery_saver_auto"
    const val BATTERY_SAVER_OFF_CHARGED = "battery_saver_off_charged"
    const val LOCATION = "location"
    const val LANGUAGE = "language"
    const val TIME_FORMAT = "time_format"
    const val WATCH_NAME = "watch_name"
    const val ABOUT_ID = "about_id"
    const val ABOUT_MODEL = "about_model"
    const val ABOUT_SECONDOS = "about_secondos"
    const val ABOUT_ANDROID = "about_android"
    const val ABOUT_SECURITY_PATCH = "about_security_patch"
    const val ABOUT_BUILD = "about_build"
    const val ABOUT_SERIAL = "about_serial"
    const val ABOUT_WIFI_MAC = "about_wifi_mac"
    const val ABOUT_BT_ADDRESS = "about_bt_address"
    const val ABOUT_UPTIME = "about_uptime"
    const val ABOUT_STORAGE = "about_storage"
}
