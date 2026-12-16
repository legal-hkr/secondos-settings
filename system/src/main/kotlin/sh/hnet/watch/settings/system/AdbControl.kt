package sh.hnet.watch.settings.system

import android.content.Context
import android.debug.AdbManager
import android.os.IBinder

/** A computer paired for wireless debugging: its id (to forget it) and name. */
data class PairedComputer(val guid: String, val name: String)

/**
 * ADB's authorizations and wireless debugging (LOGIKA §9, §10): `IAdbManager`, hidden on Android 11 (reached through `ServiceManager`, as AOSP's Settings and SystemUI do), held under `MANAGE_DEBUGGING`. The constants are Android 11's `AdbManager` values.
 */
class AdbControl(private val context: Context) {
    private val service: Any? by lazy {
        val binder = callHiddenStatic("android.os.ServiceManager", "getService", arrayOf(String::class.java), "adb") as? IBinder
        binder?.let { callHiddenStatic("android.debug.IAdbManager\$Stub", "asInterface", arrayOf(IBinder::class.java), it) }
    }

    /** The hardware and Android allow wireless debugging (system API). */
    val wifiSupported: Boolean get() = context.getSystemService(AdbManager::class.java)?.isAdbWifiSupported == true

    /** The answer to "Allow USB debugging?" for the computer's [publicKey]; [always] remembers the computer. */
    fun allowUsb(always: Boolean, publicKey: String) = call("allowDebugging", arrayOf(BOOLEAN, String::class.java), always, publicKey)

    fun denyUsb() = call("denyDebugging", emptyArray())

    /** The answer to "Allow debugging on this network?" for the network [bssid]; [always] remembers it. */
    fun allowWifi(always: Boolean, bssid: String) = call("allowWirelessDebugging", arrayOf(BOOLEAN, String::class.java), always, bssid)

    fun denyWifi() = call("denyWirelessDebugging", emptyArray())

    /** Forgets every authorized computer. */
    fun clearAuthorizations() = call("clearDebuggingKeys", emptyArray())

    /** Wireless debugging's port, or null while it is off. */
    fun port(): Int? = (call("getAdbWirelessPort", emptyArray()) as? Int)?.takeIf { it > 0 }

    fun pairedComputers(): List<PairedComputer> {
        val map = call("getPairedDevices", emptyArray()) as? Map<*, *> ?: return emptyList()
        return map.values.mapNotNull { device ->
            device ?: return@mapNotNull null
            val guid = callHidden(device, "getGuid", emptyArray()) as? String ?: return@mapNotNull null
            PairedComputer(guid, callHidden(device, "getDeviceName", emptyArray()) as? String ?: guid)
        }
    }

    fun forget(guid: String) = call("unpairDevice", arrayOf(String::class.java), guid)

    /** Starts pairing by code: the code comes in [ACTION_PAIRING_RESULT] with [STATUS_PAIRING_CODE]. */
    fun startPairing() = call("enablePairingByPairingCode", emptyArray())

    fun stopPairing() = call("disablePairing", emptyArray())

    private fun call(name: String, types: Array<Class<*>>, vararg args: Any?): Any? = service?.let { callHidden(it, name, types, *args) }

    companion object {
        /** Wireless debugging's state and its port (`AdbManager.WIRELESS_DEBUG_STATE_CHANGED_ACTION`). */
        const val ACTION_STATE = "com.android.server.adb.WIRELESS_DEBUG_STATUS"

        /** The paired computers changed. */
        const val ACTION_PAIRED = "com.android.server.adb.WIRELESS_DEBUG_PAIRED_DEVICES"

        /** Pairing by code: the code, then the result. */
        const val ACTION_PAIRING_RESULT = "com.android.server.adb.WIRELESS_DEBUG_PAIRING_RESULT"
        const val EXTRA_STATUS = "status"
        const val EXTRA_CODE = "pairing_code"
        const val EXTRA_PORT = "adb_port"
        const val STATUS_FAIL = 0
        const val STATUS_SUCCESS = 1
        const val STATUS_CANCELLED = 2
        const val STATUS_PAIRING_CODE = 3

        /** `Settings.Global.ADB_WIFI_ENABLED` (hidden on Android 11). */
        const val SETTING_WIFI_ENABLED = "adb_wifi_enabled"
    }
}
