package sh.hnet.watch.settings.system

import android.app.timedetector.TimeDetector
import android.app.timezonedetector.TimeZoneDetector
import android.app.usage.StorageStatsManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.LocaleList
import android.os.PowerManager
import android.os.SystemProperties
import android.os.UserHandle
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import com.android.internal.app.LocalePicker
import java.util.Locale

/** The rest of the platform Settings reads or sets (LOGIKA §7, §8). */
class PlatformControl(private val context: Context) {
    /** USB's state (system API, `UsbManager.ACTION_USB_STATE`) and whether a cable is in. */
    val usbStateAction: String = UsbManager.ACTION_USB_STATE
    val usbConnectedExtra: String = UsbManager.USB_CONNECTED

    /** Airplane mode (system API, `NETWORK_AIRPLANE_MODE`): Android's default radios, as the launcher. */
    fun setAirplaneMode(on: Boolean) {
        context.getSystemService(ConnectivityManager::class.java).setAirplaneMode(on)
    }

    /**
     * The time set by hand, as AOSP 11's Settings sets it (LOGIKA-1 §6): through the time detector
     * (`SUGGEST_MANUAL_TIME_AND_ZONE`), the same mechanism the bridge feeds with the phone's time.
     */
    fun setManualTime(utcMillis: Long) {
        // Android 11 takes a time set by hand only with "Automatycznie" off (TimeDetectorStrategyImpl), as AOSP's
        // Settings turns it off before its pickers: the first run's date step sets it by hand (owner's test, 17 Dec
        // 2026: the time set there was ignored). Pairing a phone turns it on again (the bridge).
        Settings.Global.putInt(context.contentResolver, Settings.Global.AUTO_TIME, 0)
        context.getSystemService(TimeDetector::class.java)?.suggestManualTime(TimeDetector.createManualTimeSuggestion(utcMillis, "SecondOS Settings"))
    }

    /**
     * The zone set by hand, through the zone detector. Android 11 takes it only while automatic zone is off
     * (`TimeZoneDetectorStrategyImpl`): SecondOS's default is off (the watch has no mobile network), and it is
     * switched off here too for a watch set up before that default.
     */
    fun setManualZone(zoneId: String) {
        Settings.Global.putInt(context.contentResolver, Settings.Global.AUTO_TIME_ZONE, 0)
        context.getSystemService(TimeZoneDetector::class.java)?.suggestManualTimeZone(TimeZoneDetector.createManualTimeZoneSuggestion(zoneId, "SecondOS Settings"))
    }

    /** A system property (system API). */
    fun property(name: String): String = SystemProperties.get(name)

    /** The serial number (`READ_PRIVILEGED_PHONE_STATE`). */
    fun serial(): String? = try {
        Build.getSerial()
    } catch (e: SecurityException) {
        logFailure("Serial", e)
        null
    }

    /** No other app's window is drawn over [window] (system API, `HIDE_NON_SYSTEM_OVERLAY_WINDOWS`): the system dialogs that grant something, as SystemUI's and AOSP Settings' own (review: tapjacking). */
    fun hideOverlays(window: Window) {
        window.addSystemFlags(WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS)
    }

    /** An app's name, for "Aplikacja: …"; the package name when there is no such app. */
    fun appLabel(packageName: String): String = try {
        context.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(packageName, 0)).toString() }
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    /**
     * The watch's Bluetooth name and address from the adapter itself (`LOCAL_MAC_ADDRESS` gives the real address):
     * for a reader that needs nothing else of Bluetooth – [BluetoothControl] opens the audio profiles and keeps them.
     */
    fun bluetoothName(): String? = context.getSystemService(BluetoothManager::class.java)?.adapter?.name

    fun bluetoothAddress(): String? = context.getSystemService(BluetoothManager::class.java)?.adapter?.address

    /**
     * The system's first language as Android has it now (`LocalePicker`, hidden): an app's own resources follow a
     * change only a moment later, on its main thread (review: read right after a change, they still said the old one).
     */
    fun language(): Locale = LocalePicker.getLocales()[0]

    /** The system's languages, as AOSP's Settings sets them (`LocalePicker`, hidden; `CHANGE_CONFIGURATION`): every app follows. */
    fun setLanguage(locale: Locale) {
        LocalePicker.updateLocales(LocaleList(locale))
    }

    /**
     * The time format: the setting (`TIME_12_24`: "24", "12", or none for the language's), then Android's time broadcast with the choice, as AOSP's Settings (`TimeFormatPreferenceController.update24HourFormat`): clocks in other processes change at once. A protected broadcast: only the system uid sends it.
     */
    fun setTimeFormat(value: String?) {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, value)
        val choice = when (value) {
            "24" -> Intent.EXTRA_TIME_PREF_VALUE_USE_24_HOUR
            "12" -> Intent.EXTRA_TIME_PREF_VALUE_USE_12_HOUR
            else -> Intent.EXTRA_TIME_PREF_VALUE_USE_LOCALE_DEFAULT
        }
        context.sendBroadcastToAll(
            Intent(Intent.ACTION_TIME_CHANGED)
                .addFlags(Intent.FLAG_RECEIVER_INCLUDE_BACKGROUND)
                .putExtra(Intent.EXTRA_TIME_PREF_24_HOUR_FORMAT, choice),
        )
    }

    /** Battery saver on or off (system API, `POWER_SAVER`). */
    fun setBatterySaver(on: Boolean) {
        context.getSystemService(PowerManager::class.java).setPowerSaveModeEnabled(on)
    }

    /** Erases the watch (system API: Android's reset broadcast to itself, `MASTER_CLEAR`): it restarts into recovery. */
    fun factoryReset() {
        context.sendBroadcastAsUser(
            Intent(Intent.ACTION_FACTORY_RESET)
                .setPackage("android")
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(Intent.EXTRA_REASON, "secondos-settings"),
            // To Android's own receiver, which runs for the system user
            UserHandle.SYSTEM,
        )
    }

    /** The internal storage's size in bytes. */
    fun storageTotal(): Long = context.getSystemService(StorageStatsManager::class.java).getTotalBytes(StorageManager.UUID_DEFAULT)

    fun storageFree(): Long = context.getSystemService(StorageStatsManager::class.java).getFreeBytes(StorageManager.UUID_DEFAULT)
}
