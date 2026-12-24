package sh.hnet.watch.settings.system

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import java.util.UUID

/** What a device is, for its icon (SPEC §3.2.7): from its Bluetooth class. */
enum class BluetoothKind { HEADPHONES, HEART_RATE, SPEAKER, WATCH, PHONE, OTHER }

/** A device: its address, the name shown (the alias, else its own name), what it is. */
data class BluetoothItem(val address: String, val name: String, val kind: BluetoothKind)

/** How a pairing asks (SPEC §3.2.8). DISPLAY_PASSKEY and DISPLAY_PIN: the watch shows a code the other device types. */
enum class PairingVariant { CONFIRM_PASSKEY, CONSENT, PIN, DISPLAY_PASSKEY, DISPLAY_PIN, UNSUPPORTED }

/**
 * Bluetooth as Android 11 has it (LOGIKA-1 §5, §6): the public calls, the system API (`BLUETOOTH_PRIVILEGED`) and the hidden one (visibility, a device's battery and alias). Profile proxies (A2DP, headset) are opened once and kept.
 */
class BluetoothControl(private val context: Context) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var a2dp: BluetoothA2dp? = null
    private var headset: BluetoothHeadset? = null

    /** Called (main thread) when a profile proxy comes or goes: connection states read before were incomplete. */
    var onProfilesChanged: (() -> Unit)? = null

    init {
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dp = proxy as BluetoothA2dp
                    BluetoothProfile.HEADSET -> headset = proxy as BluetoothHeadset
                }
                onProfilesChanged?.invoke()
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dp = null
                    BluetoothProfile.HEADSET -> headset = null
                }
                onProfilesChanged?.invoke()
            }
        }
        adapter?.getProfileProxy(context, listener, BluetoothProfile.A2DP)
        adapter?.getProfileProxy(context, listener, BluetoothProfile.HEADSET)
    }

    val present: Boolean get() = adapter != null
    val enabled: Boolean get() = adapter?.isEnabled == true

    /** Turning on (true) or off (false); null when settled (its BLE layer's first second reads "off" to apps). */
    val changingTo: Boolean? get() = when (adapter?.state) {
        BluetoothAdapter.STATE_TURNING_ON -> true
        BluetoothAdapter.STATE_TURNING_OFF -> false
        else -> null
    }

    fun setEnabled(on: Boolean): Boolean = adapter?.let { if (on) it.enable() else it.disable() } ?: false

    /** The watch's name for other devices. */
    var name: String
        get() = adapter?.name.orEmpty()
        set(value) {
            adapter?.setName(value)
        }

    /** The watch's Bluetooth address (`LOCAL_MAC_ADDRESS` gives the real one). */
    val address: String? get() = adapter?.address

    fun bonded(): List<BluetoothItem> = adapter?.bondedDevices.orEmpty().map(::itemOf)

    fun item(address: String): BluetoothItem? = device(address)?.let(::itemOf)

    fun isBonded(address: String): Boolean = device(address)?.bondState == BluetoothDevice.BOND_BONDED

    /**
     * Connected for audio (A2DP or headset), what "Połączenie" switches – as AOSP's Settings count a device connected by its profiles, not by the link: a phone opens a link of its own for a moment (review, 16 Dec 2026), and a link outlives its profiles by seconds.
     */
    fun isConnected(address: String): Boolean {
        val device = device(address) ?: return false
        return listOfNotNull(a2dp?.getConnectionState(device), headset?.getConnectionState(device)).any { it == BluetoothProfile.STATE_CONNECTED }
    }

    /** An audio profile connecting (true) or disconnecting (false) the device; null when none is. */
    fun connectionChangingTo(address: String): Boolean? {
        val device = device(address) ?: return null
        val states = listOfNotNull(a2dp?.getConnectionState(device), headset?.getConnectionState(device))
        return when {
            BluetoothProfile.STATE_CONNECTING in states -> true
            BluetoothProfile.STATE_DISCONNECTING in states -> false
            else -> null
        }
    }

    /** The battery a connected device reports, 0–100, or null (hidden API on Android 11). */
    fun battery(address: String): Int? = device(address)?.batteryLevel?.takeIf { it in 0..100 }

    /** The name the user gave a device (hidden API on Android 11). */
    fun setAlias(address: String, alias: String) {
        device(address)?.setAlias(alias)
    }

    /**
     * Connects or disconnects a device's audio profiles: Android 11 connects a profile that becomes allowed and disconnects one that becomes forbidden (`A2dpService.setConnectionPolicy`). False when nothing can happen: no audio profile on the device to connect (a phone offers only the gateway's side; Android refuses at once with "Remote does not have A2DP Sink UUID", owner's test, 16 Dec 2026), or none connected to disconnect.
     */
    fun setConnected(address: String, on: Boolean): Boolean {
        val device = device(address) ?: return false
        if (on && device.uuids?.none { it.uuid in AUDIO_SINKS } == true) return false
        val policy = if (on) BluetoothProfile.CONNECTION_POLICY_ALLOWED else BluetoothProfile.CONNECTION_POLICY_FORBIDDEN
        var acted = false
        a2dp?.takeIf { on || it.getConnectionState(device) != BluetoothProfile.STATE_DISCONNECTED }?.let { acted = it.setConnectionPolicy(device, policy) || acted }
        headset?.takeIf { on || it.getConnectionState(device) != BluetoothProfile.STATE_DISCONNECTED }?.let { acted = it.setConnectionPolicy(device, policy) || acted }
        return acted
    }

    /** The device's bond is being made. */
    fun isBonding(address: String): Boolean = device(address)?.bondState == BluetoothDevice.BOND_BONDING

    /** Visible to other devices (hidden API on Android 11: the public way is the dialog Settings draws itself). [seconds] is only what Android tells others: ending it is the caller's. */
    fun setDiscoverable(seconds: Int) {
        adapter?.setScanMode(BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE, seconds * 1000L)
    }

    /** Back to connectable only. */
    fun setNotDiscoverable() {
        adapter?.setScanMode(BluetoothAdapter.SCAN_MODE_CONNECTABLE)
    }

    val discovering: Boolean get() = adapter?.isDiscovering == true

    fun startDiscovery(): Boolean = adapter?.startDiscovery() ?: false

    fun cancelDiscovery() {
        adapter?.cancelDiscovery()
    }

    fun createBond(address: String): Boolean = device(address)?.createBond() ?: false

    fun cancelBond(address: String) {
        device(address)?.cancelBondProcess()
    }

    fun removeBond(address: String): Boolean = device(address)?.removeBond() ?: false

    fun confirmPairing(address: String, accept: Boolean) {
        device(address)?.setPairingConfirmation(accept)
    }

    fun setPin(address: String, pin: String) {
        device(address)?.setPin(pin.toByteArray())
    }

    /** A shown code acknowledged as soon as it is on screen (AOSP's `BluetoothPairingController.notifyDialogDisplayed`): the passkey confirmed, the PIN given to the stack; the other device's typing completes the pairing. */
    fun codeShown(address: String, variant: PairingVariant, code: String) {
        when (variant) {
            PairingVariant.DISPLAY_PASSKEY -> confirmPairing(address, true)
            PairingVariant.DISPLAY_PIN -> setPin(address, code)
            else -> Unit
        }
    }

    private fun device(address: String): BluetoothDevice? = adapter?.takeIf { BluetoothAdapter.checkBluetoothAddress(address) }?.getRemoteDevice(address)

    private fun itemOf(device: BluetoothDevice): BluetoothItem = BluetoothItem(device.address, device.alias ?: device.name ?: device.address, kindOf(device.bluetoothClass))

    /**
     * Refuses a device's request for the watch's phonebook, messages or SIM (Bluetooth's `ACTION_CONNECTION_ACCESS_REQUEST`, sent to the pairing UI package, SecondOS's overlay): the watch shares none, and an unanswered request leaves the device waiting (a headset's AT+CPBR, review). The reply AOSP's `BluetoothPermissionRequest` sends, to the component that asked.
     */
    fun refuseAccess(request: Intent) {
        val reply = Intent(BluetoothDevice.ACTION_CONNECTION_ACCESS_REPLY)
            .putExtra(BluetoothDevice.EXTRA_CONNECTION_ACCESS_RESULT, BluetoothDevice.CONNECTION_ACCESS_NO)
            .putExtra(BluetoothDevice.EXTRA_DEVICE, request.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE))
            .putExtra(BluetoothDevice.EXTRA_ACCESS_REQUEST_TYPE, request.getIntExtra(BluetoothDevice.EXTRA_ACCESS_REQUEST_TYPE, 0))
        val packageName = request.getStringExtra(BluetoothDevice.EXTRA_PACKAGE_NAME)
        val className = request.getStringExtra(BluetoothDevice.EXTRA_CLASS_NAME)
        if (packageName != null && className != null) reply.setClassName(packageName, className)
        context.sendBroadcastAsUser(reply, UserHandle.CURRENT, Manifest.permission.BLUETOOTH_ADMIN)
    }

    companion object {
        /** The device a Bluetooth broadcast is about. */
        fun addressOf(intent: Intent): String? = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.address

        /** A found device's name (`ACTION_FOUND`), or null for an unnamed one. */
        fun foundName(intent: Intent): String? = intent.getStringExtra(BluetoothDevice.EXTRA_NAME)?.takeIf { it.isNotBlank() }

        /** A found device's kind (`ACTION_FOUND`). */
        fun foundKind(intent: Intent): BluetoothKind = kindOf(intent.getParcelableExtra(BluetoothDevice.EXTRA_CLASS))

        /** A pairing request's variant (the hidden ones by their Android 11 values, `BluetoothDevice.PAIRING_VARIANT_*`). */
        fun variantOf(intent: Intent): PairingVariant = when (intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)) {
            BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION -> PairingVariant.CONFIRM_PASSKEY
            BluetoothDevice.PAIRING_VARIANT_PIN, PAIRING_VARIANT_PIN_16_DIGITS -> PairingVariant.PIN
            PAIRING_VARIANT_CONSENT, PAIRING_VARIANT_OOB_CONSENT -> PairingVariant.CONSENT
            PAIRING_VARIANT_DISPLAY_PASSKEY -> PairingVariant.DISPLAY_PASSKEY
            PAIRING_VARIANT_DISPLAY_PIN -> PairingVariant.DISPLAY_PIN
            else -> PairingVariant.UNSUPPORTED
        }

        /** A pairing request's code: the passkey to compare or show, zero-padded to six digits; a PIN to show as it is. */
        fun pairingCode(intent: Intent): String? {
            val key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, -1)
            if (key < 0) return null
            return if (intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1) == PAIRING_VARIANT_DISPLAY_PIN) key.toString() else "%06d".format(key)
        }

        /** The new bond state of `ACTION_BOND_STATE_CHANGED`: bonded, none (failed or removed), or bonding. */
        fun bondState(intent: Intent): Int = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)

        /** The audio roles a device needs for the watch to connect to it: A2DP sink, hands-free, headset (Bluetooth assigned numbers; `BluetoothUuid` is hidden). */
        private val AUDIO_SINKS = setOf("0000110b", "0000111e", "00001108").map { UUID.fromString("$it-0000-1000-8000-00805f9b34fb") }.toSet()

        private const val PAIRING_VARIANT_CONSENT = 3
        private const val PAIRING_VARIANT_DISPLAY_PASSKEY = 4
        private const val PAIRING_VARIANT_DISPLAY_PIN = 5
        private const val PAIRING_VARIANT_OOB_CONSENT = 6
        private const val PAIRING_VARIANT_PIN_16_DIGITS = 7

        /** A device's battery broadcast (hidden on Android 11), and its level extra. */
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"

        private fun kindOf(type: BluetoothClass?): BluetoothKind {
            type ?: return BluetoothKind.OTHER
            return when (type.deviceClass) {
                BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER, BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> BluetoothKind.SPEAKER
                BluetoothClass.Device.HEALTH_PULSE_RATE, BluetoothClass.Device.HEALTH_PULSE_OXIMETER -> BluetoothKind.HEART_RATE
                BluetoothClass.Device.WEARABLE_WRIST_WATCH -> BluetoothKind.WATCH
                else -> when (type.majorDeviceClass) {
                    BluetoothClass.Device.Major.AUDIO_VIDEO -> BluetoothKind.HEADPHONES
                    BluetoothClass.Device.Major.PHONE -> BluetoothKind.PHONE
                    BluetoothClass.Device.Major.HEALTH -> BluetoothKind.HEART_RATE
                    else -> BluetoothKind.OTHER
                }
            }
        }
    }
}
