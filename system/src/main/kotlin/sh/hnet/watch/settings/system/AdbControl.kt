package sh.hnet.watch.settings.system

import android.content.Context
import android.debug.AdbManager
import android.debug.IAdbManager
import android.debug.PairDevice
import android.os.ServiceManager

/** A computer paired for wireless debugging: its id (to forget it) and name. */
data class PairedComputer(val guid: String, val name: String)

/**
 * ADB's authorizations and wireless debugging (LOGIKA-1 §9, §10): `IAdbManager`, hidden on Android 11 (from `ServiceManager`, as AOSP's Settings and SystemUI do), held under `MANAGE_DEBUGGING`. The constants are Android 11's `AdbManager` values.
 */
class AdbControl(private val context: Context) {
    private val service: IAdbManager? by lazy { ServiceManager.getService(Context.ADB_SERVICE)?.let(IAdbManager.Stub::asInterface) }

    /** The hardware and Android allow wireless debugging (system API). */
    val wifiSupported: Boolean get() = context.getSystemService(AdbManager::class.java)?.isAdbWifiSupported == true

    /** The answer to "Allow USB debugging?" for the computer's [publicKey]; [always] remembers the computer. */
    fun allowUsb(always: Boolean, publicKey: String) {
        remote("allowDebugging") { service?.allowDebugging(always, publicKey) }
    }

    fun denyUsb() {
        remote("denyDebugging") { service?.denyDebugging() }
    }

    /** The answer to "Allow debugging on this network?" for the network [bssid]; [always] remembers it. */
    fun allowWifi(always: Boolean, bssid: String) {
        remote("allowWirelessDebugging") { service?.allowWirelessDebugging(always, bssid) }
    }

    fun denyWifi() {
        remote("denyWirelessDebugging") { service?.denyWirelessDebugging() }
    }

    /** Forgets every authorized computer. */
    fun clearAuthorizations() {
        remote("clearDebuggingKeys") { service?.clearDebuggingKeys() }
    }

    /** Wireless debugging's port, or null while it is off. */
    fun port(): Int? = remote("getAdbWirelessPort") { service?.adbWirelessPort }?.takeIf { it > 0 }

    /** The paired computers (AIDL gives an untyped map of `PairDevice` by key). */
    fun pairedComputers(): List<PairedComputer> =
        remote("getPairedDevices") { service?.pairedDevices }.orEmpty().values.filterIsInstance<PairDevice>().map { PairedComputer(it.guid, it.deviceName ?: it.guid) }

    fun forget(guid: String) {
        remote("unpairDevice") { service?.unpairDevice(guid) }
    }

    /** Starts pairing by code: the code comes in [ACTION_PAIRING_RESULT] with [STATUS_PAIRING_CODE]. */
    fun startPairing() {
        remote("enablePairingByPairingCode") { service?.enablePairingByPairingCode() }
    }

    fun stopPairing() {
        remote("disablePairing") { service?.disablePairing() }
    }

    companion object {
        /** Wireless debugging's state and its port. */
        const val ACTION_STATE = AdbManager.WIRELESS_DEBUG_STATE_CHANGED_ACTION

        /** The paired computers changed. */
        const val ACTION_PAIRED = AdbManager.WIRELESS_DEBUG_PAIRED_DEVICES_ACTION

        /** Pairing by code: the code, then the result. */
        const val ACTION_PAIRING_RESULT = AdbManager.WIRELESS_DEBUG_PAIRING_RESULT_ACTION
        const val EXTRA_STATUS = AdbManager.WIRELESS_STATUS_EXTRA
        const val EXTRA_CODE = AdbManager.WIRELESS_PAIRING_CODE_EXTRA
        const val EXTRA_PORT = AdbManager.WIRELESS_DEBUG_PORT_EXTRA
        const val STATUS_FAIL = AdbManager.WIRELESS_STATUS_FAIL
        const val STATUS_SUCCESS = AdbManager.WIRELESS_STATUS_SUCCESS
        const val STATUS_CANCELLED = AdbManager.WIRELESS_STATUS_CANCELLED
        const val STATUS_PAIRING_CODE = AdbManager.WIRELESS_STATUS_PAIRING_CODE

        /** `Settings.Global.ADB_WIFI_ENABLED`. */
        const val SETTING_WIFI_ENABLED = android.provider.Settings.Global.ADB_WIFI_ENABLED
    }
}
