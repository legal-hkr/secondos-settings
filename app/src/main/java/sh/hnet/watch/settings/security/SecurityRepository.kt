package sh.hnet.watch.settings.security

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.system.LockControl
import sh.hnet.watch.settings.system.Pin
import sh.hnet.watch.settings.system.PinCheck

/** The screen lock as the screens show it (SPEC §3.11). [pinLength]: 0 when unknown. */
data class LockInfo(val secure: Boolean = false, val pinLength: Int = 0, val lockOffWrist: Boolean = false)

/**
 * The screen lock for every screen of the process (LOGIKA-4 §4): read off the main thread (binder calls into `LockSettingsService`), again after each change of ours and when a screen asks (a PIN may be set another way, e.g. `adb shell locksettings`).
 */
class SecurityRepository(val control: LockControl, private val scope: CoroutineScope) {
    private val info = MutableStateFlow(LockInfo())
    val state: StateFlow<LockInfo> = info.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch { reload() }
    }

    /** Reads the lock again and returns it (a flow about to start needs the PIN's length). */
    suspend fun reload(): LockInfo = read().also { info.value = it }

    suspend fun check(pin: Pin): PinCheck = withContext(Dispatchers.IO) { control.check(pin) }

    suspend fun setPin(new: Pin, current: Pin?): Boolean = withContext(Dispatchers.IO) { control.setPin(new, current) }.also { info.value = read() }

    suspend fun removePin(current: Pin): Boolean = withContext(Dispatchers.IO) { control.removePin(current) }.also { info.value = read() }

    fun setLockOffWrist(on: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { control.setLockOffWrist(on) }
            info.value = read()
        }
    }

    private suspend fun read() = withContext(Dispatchers.IO) { LockInfo(control.isSecure, control.pinLength, control.lockOffWrist) }
}
