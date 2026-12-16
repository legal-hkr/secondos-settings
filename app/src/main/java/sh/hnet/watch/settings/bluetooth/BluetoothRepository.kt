package sh.hnet.watch.settings.bluetooth

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import sh.hnet.watch.settings.state.PendingSwitch
import sh.hnet.watch.settings.state.SwitchState
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.BluetoothControl
import sh.hnet.watch.settings.system.BluetoothItem

/** A paired device with its connection and battery (SPEC §3.2.7). */
data class PairedDevice(val item: BluetoothItem, val connected: Boolean, val battery: Int?)

/** Bluetooth as the screens show it. */
data class BluetoothState(val enabled: Boolean, val name: String, val paired: List<PairedDevice>, val discovering: Boolean, val switch: SwitchState) {
    companion object {
        val Initial = BluetoothState(false, "", emptyList(), false, SwitchState(on = false, busy = false))
    }
}

/**
 * Bluetooth's state while a screen collects it (LOGIKA §5), and the devices discovery finds while `bt/new` is open.
 */
class BluetoothRepository(context: Context, val control: BluetoothControl, scope: CoroutineScope) {
    private val app = context.applicationContext
    private val _found = MutableStateFlow<List<BluetoothItem>>(emptyList())
    private val power = PendingSwitch(scope, SWITCH_TIMEOUT_MS)

    /** Named devices discovery found since it started, not paired (SPEC §3.2.7). */
    val found: StateFlow<List<BluetoothItem>> = _found.asStateFlow()

    val state: StateFlow<BluetoothState> = combine(
        app.broadcasts(
            BluetoothAdapter.ACTION_STATE_CHANGED,
            BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED,
            BluetoothAdapter.ACTION_DISCOVERY_STARTED,
            BluetoothAdapter.ACTION_DISCOVERY_FINISHED,
            BluetoothDevice.ACTION_BOND_STATE_CHANGED,
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED,
            BluetoothDevice.ACTION_FOUND,
            BluetoothDevice.ACTION_NAME_CHANGED,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothControl.ACTION_BATTERY_LEVEL_CHANGED,
            ACTION_ALIAS_CHANGED,
        ).map { intent ->
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val turning = setOf(BluetoothAdapter.STATE_TURNING_ON, BluetoothAdapter.STATE_TURNING_OFF)
                    if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) in turning || intent.getIntExtra(BluetoothAdapter.EXTRA_PREVIOUS_STATE, -1) in turning) power.began()
                    // On again: a name given while it was off
                    if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON) {
                        pendingName?.let { control.name = it }
                        pendingName = null
                    }
                }
                BluetoothDevice.ACTION_FOUND -> {
                    val address = BluetoothControl.addressOf(intent)
                    val name = BluetoothControl.foundName(intent)
                    if (address != null && name != null && !control.isBonded(address) && _found.value.none { it.address == address }) {
                        _found.value = _found.value + BluetoothItem(address, name, BluetoothControl.foundKind(intent))
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    // A device that paired leaves the found list
                    val address = BluetoothControl.addressOf(intent)
                    if (address != null && control.isBonded(address)) _found.value = _found.value.filter { it.address != address }
                }
            }
        }.onStart { emit(Unit) },
        _found,
        power.target,
    ) { _, _, power -> snapshot(power) }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_MS), BluetoothState.Initial)

    private fun snapshot(powerTarget: Boolean?): BluetoothState {
        val enabled = control.enabled
        val changingTo = control.changingTo
        power.report(if (changingTo != null) null else enabled)
        val paired = if (enabled) {
            control.bonded().map { PairedDevice(it, control.isConnected(it.address), control.battery(it.address)) }
        } else {
            emptyList()
        }
        return BluetoothState(enabled, control.name, paired, enabled && control.discovering, SwitchState.of(enabled, changingTo, powerTarget))
    }

    fun setEnabled(on: Boolean) {
        power.ask(on)
        if (!control.setEnabled(on)) power.drop()
    }

    /**
     * The watch's name: Android's device name (what About shows) and Bluetooth's (SPEC §3.2.7, §3.9; LOGIKA §5). Bluetooth takes a name only while on: with it off the name waits for it (review).
     */
    fun setName(name: String) {
        Settings.Global.putString(app.contentResolver, Settings.Global.DEVICE_NAME, name)
        if (control.enabled) control.name = name else pendingName = name
    }

    private var pendingName: String? = null

    /** Discovery starts over with an empty list. */
    fun startDiscovery() {
        _found.value = emptyList()
        control.startDiscovery()
    }

    /** Discovery ended by itself: it goes on (SPEC §3.2.7), keeping what it found. */
    fun continueDiscovery() {
        control.startDiscovery()
    }

    private companion object {
        const val STOP_MS = 5_000L

        /** Bluetooth turns on or off within seconds; a change that never began is given up after this. */
        const val SWITCH_TIMEOUT_MS = 20_000L

        /** `BluetoothDevice.ACTION_ALIAS_CHANGED` (system API on Android 11). */
        const val ACTION_ALIAS_CHANGED = "android.bluetooth.device.action.ALIAS_CHANGED"
    }
}
