package sh.hnet.watch.settings.bluetooth

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import sh.hnet.watch.settings.SettingsApplication

/** The time the watch was to be visible for is over ([BluetoothRepository.makeVisible]), in place of SettingsLib's `BluetoothDiscoverableTimeoutReceiver`. */
class VisibilityEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as SettingsApplication).bluetooth.endVisible()
    }
}

/** Bluetooth turned on, from wherever: it takes the watch's name, which may have been given while it was off ([BluetoothRepository.setName]). */
class BluetoothNameReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED || intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) != BluetoothAdapter.STATE_ON) return
        val control = (context.applicationContext as SettingsApplication).bluetooth.control
        val name = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        if (!name.isNullOrEmpty() && name != control.name) control.name = name
    }
}
