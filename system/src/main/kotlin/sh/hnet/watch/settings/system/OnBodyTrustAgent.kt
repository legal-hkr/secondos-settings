package sh.hnet.watch.settings.system

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.trust.TrustAgentService
import android.util.Log

/**
 * The app gives the trust's description ("On the wrist") to [OnBodyTrustAgent]: this module has no resources of its own. A top-level type, so the app (compiled against the public SDK) doesn't have to see the agent's system-only superclass.
 */
interface WristTextHost {
    fun onWristText(): CharSequence
}

/** What the wrist's state asks of the trust agent (LOGIKA-4 §12). */
enum class WristAction { TRUST, LOCK, NONE }

/**
 * Trust on the wrist (LOGIKA-4 §12), from the off-body sensor's readings and the keyguard: the watch is trusted while it is on the wrist and was unlocked there – trust is never given to a locked watch, which Android would report as unlocked to apps and the keystore while the keyguard still asks for the PIN (`TrustManagerService.refreshDeviceLockedForUser`; review, 18 Dec 2026). Taken off after being trusted, it locks. Never trusted (unlocked on a desk), "off" locks nothing here: SecondOS's SystemUI locks an untrusted watch when its screen goes off. Pure, for tests.
 */
class WristState {
    private var onWrist = false
    private var trusted = false

    /** A reading: [onWrist] true on the wrist; [unlocked]: the keyguard isn't up. */
    fun reading(onWrist: Boolean, unlocked: Boolean): WristAction {
        this.onWrist = onWrist
        return when {
            onWrist && unlocked -> {
                trusted = true
                WristAction.TRUST
            }
            !onWrist && trusted -> {
                trusted = false
                WristAction.LOCK
            }
            else -> WristAction.NONE
        }
    }

    /** The keyguard went (the PIN): a watch on the wrist is trusted from now. */
    fun unlocked(): WristAction = if (onWrist && !trusted) {
        trusted = true
        WristAction.TRUST
    } else {
        WristAction.NONE
    }

    /** The watch locked while the trust was being given: not trusted after all. */
    fun refused() {
        trusted = false
    }
}

/**
 * Lock when taken off (SPEC §3.11, LOGIKA-4 §6, §12): Settings' trust agent (`TrustAgentService`, system API), as AOSP's own system-uid agent (Car's `CompanionDeviceSupport`). Android binds it only while a PIN is set, the agent is enabled ([LockControl.syncWristLock]) and the PIN was entered since boot or since the watch last locked; then the off-body sensor's wake-up variant and the keyguard decide ([WristState]):
 * - on the wrist and unlocked: trust. With it the watch has no keyguard, whatever its screen does ([LockControl.syncWristLock]);
 * - taken off: after [LOCK_DELAY_MS] still off the wrist (owner, 17 Dec 2026: a sleeve lifting the watch for a moment locked it during a walk), trust revoked – Android locks at once – and the screen put out (`DevicePolicyManager.lockNow`, with `LOCK_DEVICE` and no device admin since Android 11); the next unlock needs the PIN, which unbinds this agent until then. Back on the wrist within the delay, nothing happens.
 * Android 11 also ends trust after 4 hours (`TrustManagerService`); kept as AOSP has it (owner's D63), and said after setting a PIN.
 */
class OnBodyTrustAgent : TrustAgentService(), SensorEventListener {
    private val state = WristState()
    private var sensors: SensorManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val lock = Runnable {
        revokeTrust()
        getSystemService(DevicePolicyManager::class.java).lockNow()
        Log.i(TAG, "Off the wrist for ${LOCK_DELAY_MS} ms: locked")
        releaseWakeLock()
    }

    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }

    // The keyguard going (the PIN): sent after the keyguard reads as gone, so a reading before it and this cover both orders. A broadcast is late news: the watch may have locked again since
    private val userPresent = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!keyguard.isKeyguardLocked) act(state.unlocked())
        }
    }

    override fun onCreate() {
        super.onCreate()
        setManagingTrust(true)
        // Bound means a PIN is set: Android's lock as a watch needs it, should it be stale (an image from before this rule)
        LockControl(this).syncWristLock()
        // A protected broadcast (only the system sends it), from SystemUI's uid
        registerReceiver(userPresent, IntentFilter(Intent.ACTION_USER_PRESENT))
        val manager = getSystemService(SensorManager::class.java)
        // The wake-up variant: the one-argument lookup gives the non-wake-up one, whose events wait while the watch sleeps
        val sensor = manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true)
        if (sensor == null) {
            Log.w(TAG, "No wake-up off-body sensor: the watch is never trusted on the wrist")
            return
        }
        manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        sensors = manager
    }

    override fun onDestroy() {
        unregisterReceiver(userPresent)
        sensors?.unregisterListener(this)
        sensors = null
        handler.removeCallbacks(lock)
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        // 1.0 on the wrist, 0.0 off it (Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
        val onWrist = event.values[0] != 0f
        // The readings themselves, no other data: to see how long a false "off" lasts if the watch locks on the wrist again
        Log.i(TAG, if (onWrist) "Reading: on the wrist" else "Reading: off the wrist")
        act(state.reading(onWrist, unlocked = !keyguard.isKeyguardLocked))
    }

    private fun act(action: WristAction) {
        when (action) {
            WristAction.TRUST -> {
                // Back within the delay: the pending lock goes
                handler.removeCallbacks(lock)
                releaseWakeLock()
                grantTrust((application as? WristTextHost)?.onWristText() ?: "", 0, 0)
                // Locked between the check and the grant: Android keeps such trust from the keyguard, but would report the watch unlocked to apps and the keystore
                if (keyguard.isKeyguardLocked) {
                    revokeTrust()
                    state.refused()
                }
            }
            WristAction.LOCK -> {
                // The wake-up sensor's event keeps the processor up only while it is delivered: the delay holds it up itself
                val power = getSystemService(PowerManager::class.java)
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SecondOS:OffWrist").apply { acquire(LOCK_DELAY_MS + 1_000) }
                handler.postDelayed(lock, LOCK_DELAY_MS)
            }
            WristAction.NONE -> Unit
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val TAG = "OnBodyTrustAgent"

        /** How long the watch must stay off the wrist before it locks (owner, 17 Dec 2026). */
        const val LOCK_DELAY_MS = 3_000L
    }
}
