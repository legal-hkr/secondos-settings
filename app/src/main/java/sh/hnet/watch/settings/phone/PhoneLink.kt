package sh.hnet.watch.settings.phone

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sh.hnet.watch.settings.state.settingChanges

/** The phone as the bridge reports it (watch SPEC §3.3). [available]: the bridge answers at all. */
data class PhoneState(
    val available: Boolean = false,
    val paired: Boolean = false,
    val connected: Boolean = false,
    val name: String? = null,
    val lastSeen: Long = 0,
    val battery: Int? = null,
    val charging: Boolean = false,
    val removedOnPhone: Boolean = false,
    val mismatch: Int = 0,
    val mismatchVersion: String? = null,
    val pairing: Int = LinkContract.PAIRING_NONE,
    val pairingFailures: Int = 0,
    val qr: String? = null,
    val code: String? = null,
    val timeFromPhone: Boolean = true,
    val notificationsFromPhone: Boolean = true,
    val mediaFromPhone: Boolean = true,
    val zoneFromPhone: Boolean = true,
    /** "Dane o zdrowiu": what the watch measured goes to the phone, when the phone asks for it. */
    val healthToPhone: Boolean = true,
)

/** Settings' side of the bridge's [LinkContract]: its state as a flow, its actions. */
class PhoneLink(private val context: Context, private val scope: CoroutineScope) {
    private val uri: Uri = "content://${LinkContract.AUTHORITY}".toUri()
    private val stateUri: Uri = "content://${LinkContract.AUTHORITY}/state".toUri()

    val state: StateFlow<PhoneState> = context.settingChanges(stateUri)
        .map { read() }
        // An image without the bridge: no provider to observe (SecurityException on registering, review) – no phone
        .catch { e ->
            Log.w(TAG, "Bridge not observed: ${e.javaClass.simpleName}")
            emit(PhoneState())
        }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), PhoneState())

    private fun call(method: String, arg: String? = null, extras: Bundle? = null): Bundle? = try {
        context.contentResolver.call(uri, method, arg, extras)
    } catch (e: Exception) {
        // No bridge in this image, or it is restarting
        Log.w(TAG, "Bridge not available: ${e.javaClass.simpleName}")
        null
    }

    private fun read(): PhoneState {
        val b = call(LinkContract.STATE) ?: return PhoneState()
        return PhoneState(
            available = true,
            paired = b.getBoolean(LinkContract.PAIRED),
            connected = b.getBoolean(LinkContract.CONNECTED),
            name = b.getString(LinkContract.PHONE_NAME),
            lastSeen = b.getLong(LinkContract.LAST_SEEN),
            battery = if (b.containsKey(LinkContract.BATTERY)) b.getInt(LinkContract.BATTERY) else null,
            charging = b.getBoolean(LinkContract.CHARGING),
            removedOnPhone = b.getBoolean(LinkContract.REMOVED_ON_PHONE),
            mismatch = b.getInt(LinkContract.MISMATCH),
            mismatchVersion = b.getString(LinkContract.MISMATCH_VERSION),
            pairing = b.getInt(LinkContract.PAIRING),
            pairingFailures = b.getInt(LinkContract.PAIRING_FAILURES),
            qr = b.getString(LinkContract.QR),
            code = b.getString(LinkContract.CODE),
            timeFromPhone = b.getBoolean(LinkContract.FLAG_TIME, true),
            notificationsFromPhone = b.getBoolean(LinkContract.FLAG_NOTIFICATIONS, true),
            mediaFromPhone = b.getBoolean(LinkContract.FLAG_MEDIA, true),
            zoneFromPhone = b.getBoolean(LinkContract.FLAG_ZONE, true),
            healthToPhone = b.getBoolean(LinkContract.FLAG_HEALTH, true),
        )
    }

    private fun act(method: String, arg: String? = null, extras: Bundle? = null) {
        scope.launch(Dispatchers.IO) { call(method, arg, extras) }
    }

    fun startPairing() = act(LinkContract.START_PAIRING)

    fun keepPairing() = act(LinkContract.KEEP_PAIRING)

    fun stopPairing() = act(LinkContract.STOP_PAIRING)

    /** A phone is connecting, or has just connected. */
    fun pairingUnderWay(): Boolean = state.value.pairing.let { it == LinkContract.PAIRING_CONNECTING || it == LinkContract.PAIRING_CONNECTED }

    fun forget() = act(LinkContract.FORGET)

    fun setFlag(key: String, value: Boolean) = act(LinkContract.SET_FLAG, key, Bundle().apply { putBoolean(LinkContract.VALUE, value) })

    /**
     * Whether a pairing request from [address] is the phone pairing from the pairing screen, accepted without a dialog
     * (D49): the bridge says yes only for the first device connected to it over LE while the code shows. Blocking, short.
     */
    fun claimsPairing(address: String): Boolean = call(LinkContract.IS_PAIRING, address)?.getBoolean(LinkContract.VALUE) == true

    private companion object {
        const val TAG = "PhoneLink"
    }
}
