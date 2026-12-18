package sh.hnet.watch.settings.system

import android.content.ComponentName
import android.content.Context
import android.os.RemoteException
import android.os.UserHandle
import android.provider.Settings
import com.android.internal.widget.LockPatternUtils
import com.android.internal.widget.LockscreenCredential

/**
 * A PIN as Android takes it (`LockscreenCredential`, hidden): made from the typed digits without a `String`, compared and zeroed here; the app never holds its digits after typing (SPEC §2, 13: the PIN never leaves `LockSettingsService`).
 */
class Pin private constructor(internal val credential: LockscreenCredential) : AutoCloseable {
    /** Its number of digits. */
    val length: Int get() = credential.size()

    /** The same digits as [other]. */
    fun sameAs(other: Pin): Boolean = credential == other.credential

    /** Zeroes the digits; the PIN can't be used after. */
    override fun close() {
        credential.zeroize()
    }

    companion object {
        /** A PIN of [digits] (copied: the caller clears its own text). */
        fun of(digits: CharSequence): Pin = Pin(LockscreenCredential.createPin(digits))
    }
}

/** What checking a PIN gave (LOGIKA-4 §4). */
sealed interface PinCheck {
    data object Match : PinCheck

    data object Mismatch : PinCheck

    /** Android's attempt throttling (Gatekeeper): no check before [millis] have passed. */
    data class Wait(val millis: Long) : PinCheck
}

/**
 * The screen lock, as AOSP's Settings sets it (`ChooseLockPassword`, `ConfirmLockPassword`; LOGIKA-4 §4): `LockPatternUtils` (hidden) against `LockSettingsService`, which allows the system uid (`ACCESS_KEYGUARD_SECURE_STORAGE`). The checks and the writes block on Gatekeeper and the disk: never on the main thread (`LockPatternUtils` refuses it for checks).
 *
 * A watch with a PIN locks when it is taken off the wrist, and only then (owner, 18 Dec 2026; LOGIKA-4 §12): see [syncWristLock].
 */
class LockControl(private val context: Context) {
    private val utils = LockPatternUtils(context)
    private val user = UserHandle.myUserId()

    /** A PIN (or any credential) is set. */
    val isSecure: Boolean get() = utils.isSecure(user)

    /**
     * The PIN's length kept for the keyguard (LOGIKA-4 §4, D33 A), trusted as the keyguard trusts it: only for the credential it was stored with ([PinRange.HANDLE_KEY] against `sp-handle`). 0 when unknown (no PIN, or set another way): "Obecny PIN" then waits for Done instead of checking at a wrong digit.
     */
    val pinLength: Int
        get() = try {
            val settings = utils.lockSettings
            val handle = settings.getLong(PinRange.HANDLE_KEY, 0, user)
            val current = settings.getLong(LockPatternUtils.SYNTHETIC_PASSWORD_HANDLE_KEY, 0, user)
            if (handle == 0L || handle != current) {
                0
            } else {
                settings.getLong(PinRange.LENGTH_KEY, 0, user).toInt().takeIf { it in PinRange.LENGTHS } ?: 0
            }
        } catch (e: RemoteException) {
            logFailure("PIN length", e)
            0
        }

    /**
     * Checks [pin] against the set one and reports the attempt as AOSP's Settings does (`ConfirmLockPassword`: the device policy's and trust agents' counts); a match also unlocks the credential-encrypted storage and counts as strong authentication.
     */
    fun check(pin: Pin): PinCheck = try {
        if (utils.checkCredential(pin.credential, user, null)) {
            utils.reportSuccessfulPasswordAttempt(user)
            PinCheck.Match
        } else {
            utils.reportFailedPasswordAttempt(user)
            PinCheck.Mismatch
        }
    } catch (e: LockPatternUtils.RequestThrottledException) {
        PinCheck.Wait(e.timeoutMs.toLong())
    }

    /**
     * Sets [new] as the PIN in place of [current] (null: no PIN yet), keeps its length for the keyguard and sets the watch to lock off the wrist ([syncWristLock]). False when Android refused (a wrong [current]: check it first).
     */
    fun setPin(new: Pin, current: Pin?): Boolean {
        val length = new.length
        val ok = refused {
            if (current != null) {
                utils.setLockCredential(new.credential, current.credential, user)
            } else {
                LockscreenCredential.createNone().use { utils.setLockCredential(new.credential, it, user) }
            }
        }
        if (!ok) return false
        storeLength(length)
        syncWristLock()
        return true
    }

    /** Removes the PIN (the screen lock goes with it); [current] is the set one. */
    fun removePin(current: Pin): Boolean {
        val ok = refused { LockscreenCredential.createNone().use { utils.setLockCredential(it, current.credential, user) } }
        if (ok) {
            storeLength(0)
            syncWristLock()
        }
        return ok
    }

    /**
     * `setLockCredential` reports a refusal as false, but the lock service's other failures arrive as runtime exceptions (a binder failure rethrown, a feature or state precondition): a refusal too, not a crash of Settings.
     */
    private inline fun refused(write: () -> Boolean): Boolean = try {
        write()
    } catch (e: RuntimeException) {
        logFailure("Screen lock", e)
        false
    }

    /**
     * Sets Android's lock to what a watch needs (LOGIKA-4 §12), from whether a PIN is set; writes only what differs, so it can run whenever the state may be stale (a PIN set another way, an image from before this rule).
     *
     * With a PIN: Settings' trust agent is enabled (`LockPatternUtils.setEnabledTrustAgents`, as AOSP's list of agents; Android enables system agents by itself only on a new data partition); the keyguard doesn't lock because the screen went off (AOSP's "lock after" at its longest, the power key not locking at once) – on the wrist a trusted watch has no keyguard at all – and Android locks at once when trust ends (`LOCK_SCREEN_WHEN_TRUST_LOST`). A watch asleep without trust is locked by SecondOS's SystemUI (`WatchLockPolicy`).
     *
     * Without a PIN: AOSP's defaults, the agent not enabled.
     */
    fun syncWristLock() {
        try {
            val secure = utils.isSecure(user)
            val agents = utils.getEnabledTrustAgents(user).orEmpty()
            if ((agent in agents) != secure) utils.setEnabledTrustAgents(if (secure) agents + agent else agents - agent, user)
            if (utils.getPowerButtonInstantlyLocks(user) == secure) utils.setPowerButtonInstantlyLocks(!secure, user)
            putSecure(SettingKeys.LOCK_AFTER_TIMEOUT, if (secure) Int.MAX_VALUE else SettingKeys.LOCK_AFTER_TIMEOUT_DEFAULT, SettingKeys.LOCK_AFTER_TIMEOUT_DEFAULT)
            putSecure(SettingKeys.LOCK_WHEN_TRUST_LOST, if (secure) 1 else 0, 0)
        } catch (e: RuntimeException) {
            // The lock service's failures arrive as runtime exceptions: the next sync sets it
            logFailure("Lock off the wrist", e)
        }
    }

    private fun putSecure(key: String, value: Int, default: Int) {
        val resolver = context.contentResolver
        if (Settings.Secure.getInt(resolver, key, default) != value) Settings.Secure.putInt(resolver, key, value)
    }

    private val agent = ComponentName(context, OnBodyTrustAgent::class.java)

    /** Keeps the PIN's [length] (0: none) with the credential it belongs to ([PinRange.HANDLE_KEY]). */
    private fun storeLength(length: Int) {
        try {
            val settings = utils.lockSettings
            val handle = if (length > 0) settings.getLong(LockPatternUtils.SYNTHETIC_PASSWORD_HANDLE_KEY, 0, user) else 0
            settings.setLong(PinRange.LENGTH_KEY, length.toLong(), user)
            settings.setLong(PinRange.HANDLE_KEY, handle, user)
        } catch (e: RemoteException) {
            logFailure("PIN length", e)
        }
    }
}
