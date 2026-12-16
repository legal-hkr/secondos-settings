package sh.hnet.watch.settings.state

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import sh.hnet.watch.settings.system.AdbControl

/** The global switches Settings shows (SPEC §3.2.9, §3.10). */
data class SystemSwitches(
    val airplane: Boolean,
    val developer: Boolean,
    val usbDebugging: Boolean,
    val wifiDebugging: Boolean,
    val stayAwake: Boolean,
    val showTaps: Boolean,
    val pointer: Boolean,
    val windowScale: Float,
    val transitionScale: Float,
    val animatorScale: Float,
    /** Android's device name: the watch's name, also while Bluetooth is off (SPEC §3.9). */
    val deviceName: String,
)

/**
 * Global and system settings, read whenever one changes (the launcher reads airplane mode the same way, so both always agree). Writes go straight to the settings: `WRITE_SECURE_SETTINGS`, and the system observes them (the window manager its animation scales, LOGIKA §9).
 */
class SystemState(context: Context, scope: CoroutineScope) {
    private val resolver = context.applicationContext.contentResolver

    val switches: StateFlow<SystemSwitches> = context.applicationContext.settingChanges(
        Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON),
        Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
        Settings.Global.getUriFor(Settings.Global.ADB_ENABLED),
        Settings.Global.getUriFor(AdbControl.SETTING_WIFI_ENABLED),
        Settings.Global.getUriFor(Settings.Global.STAY_ON_WHILE_PLUGGED_IN),
        Settings.System.getUriFor(SHOW_TOUCHES),
        Settings.System.getUriFor(POINTER_LOCATION),
        Settings.Global.getUriFor(Settings.Global.WINDOW_ANIMATION_SCALE),
        Settings.Global.getUriFor(Settings.Global.TRANSITION_ANIMATION_SCALE),
        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
        Settings.Global.getUriFor(Settings.Global.DEVICE_NAME),
    ).map { read() }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), read())

    private fun global(name: String) = Settings.Global.getInt(resolver, name, 0) != 0

    private fun read() = SystemSwitches(
        airplane = global(Settings.Global.AIRPLANE_MODE_ON),
        developer = global(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
        usbDebugging = global(Settings.Global.ADB_ENABLED),
        wifiDebugging = global(AdbControl.SETTING_WIFI_ENABLED),
        stayAwake = global(Settings.Global.STAY_ON_WHILE_PLUGGED_IN),
        showTaps = Settings.System.getInt(resolver, SHOW_TOUCHES, 0) != 0,
        pointer = Settings.System.getInt(resolver, POINTER_LOCATION, 0) != 0,
        windowScale = Settings.Global.getFloat(resolver, Settings.Global.WINDOW_ANIMATION_SCALE, 1f),
        transitionScale = Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f),
        animatorScale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
        deviceName = Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME).orEmpty(),
    )

    fun setDeveloper(on: Boolean) {
        Settings.Global.putInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, if (on) 1 else 0)
        if (!on) {
            // Android doesn't turn the options off with their switch: AOSP's Settings does it itself (LOGIKA §9), so nothing stays on behind a hidden screen (review)
            Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 0)
            Settings.Global.putInt(resolver, AdbControl.SETTING_WIFI_ENABLED, 0)
            Settings.Global.putInt(resolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0)
            Settings.System.putInt(resolver, SHOW_TOUCHES, 0)
            Settings.System.putInt(resolver, POINTER_LOCATION, 0)
            listOf(Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE).forEach { Settings.Global.putFloat(resolver, it, 1f) }
        }
    }

    fun setUsbDebugging(on: Boolean) = Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, if (on) 1 else 0)

    fun setWifiDebugging(on: Boolean) = Settings.Global.putInt(resolver, AdbControl.SETTING_WIFI_ENABLED, if (on) 1 else 0)

    /** Stays awake on every charger (SPEC §3.10: all sources). */
    fun setStayAwake(on: Boolean) = Settings.Global.putInt(resolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, if (on) STAY_ON_ALL else 0)

    fun setShowTaps(on: Boolean) = Settings.System.putInt(resolver, SHOW_TOUCHES, if (on) 1 else 0)

    fun setPointer(on: Boolean) = Settings.System.putInt(resolver, POINTER_LOCATION, if (on) 1 else 0)

    fun setScale(name: String, scale: Float) = Settings.Global.putFloat(resolver, name, scale)

    companion object {
        /** `Settings.System.SHOW_TOUCHES` and `POINTER_LOCATION`: system settings outside the public API on Android 11 (LOGIKA §9). */
        const val SHOW_TOUCHES = "show_touches"
        const val POINTER_LOCATION = "pointer_location"

        /** AC, USB and wireless (`BatteryManager.BATTERY_PLUGGED_*`). */
        const val STAY_ON_ALL = 7
    }
}
