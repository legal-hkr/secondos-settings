package sh.hnet.watch.settings.state

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The system's broadcasts of [actions] while collected. Exported: they come from other uids (the Bluetooth app, system_server), which a not-exported receiver on Android 11 never gets (the launcher's lesson). [registered] runs once the receiver is in place (to ask for something whose answer is a broadcast).
 */
fun Context.broadcasts(vararg actions: String, registered: () -> Unit = {}): Flow<Intent> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(intent)
        }
    }
    val filter = IntentFilter().apply { actions.forEach(::addAction) }
    ContextCompat.registerReceiver(this@broadcasts, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    registered()
    awaitClose { unregisterReceiver(receiver) }
}

/** A change of one of the settings at [uris] while collected (one at once, to read the starting value). */
fun Context.settingChanges(vararg uris: Uri): Flow<Unit> = callbackFlow {
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(Unit)
        }
    }
    uris.forEach { contentResolver.registerContentObserver(it, false, observer) }
    trySend(Unit)
    awaitClose { contentResolver.unregisterContentObserver(observer) }
}
