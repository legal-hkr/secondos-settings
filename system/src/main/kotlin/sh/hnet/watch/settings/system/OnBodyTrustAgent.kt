package sh.hnet.watch.settings.system

import android.app.admin.DevicePolicyManager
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

/** What a reading of the off-body sensor asks for (LOGIKA-4 §6). */
enum class WristAction { TRUST, LOCK, NONE }

/**
 * The wrist's state from the off-body sensor's readings (LOGIKA-4 §6): on the wrist the watch is trusted; taken off after being worn it locks. The first reading is a state, not a change: "off" first (the watch unlocked on a desk) locks nothing. Pure, for tests.
 */
class WristState {
    private var worn = false

    /** A reading: [onWrist] true on the wrist. */
    fun reading(onWrist: Boolean): WristAction = when {
        onWrist -> {
            worn = true
            WristAction.TRUST
        }
        worn -> {
            worn = false
            WristAction.LOCK
        }
        else -> WristAction.NONE
    }
}

/**
 * Lock when taken off (SPEC §3.11, LOGIKA-4 §6): Settings' trust agent (`TrustAgentService`, system API), as AOSP's own system-uid agent (Car's `CompanionDeviceSupport`). Android binds it only while a PIN is set, the agent is enabled (the switch "Blokuj po zdjęciu") and the PIN was entered since boot; then the off-body sensor's wake-up variant decides:
 * - on the wrist: trust, which Android applies only after the next correct PIN (its default "extend unlock" mode) – so putting the watch on asks once;
 * - taken off: after [LOCK_DELAY_MS] still off the wrist (owner, 17 Dec 2026: a sleeve lifting the watch for a moment locked it during a walk), trust revoked and the watch locked (`DevicePolicyManager.lockNow`, with `LOCK_DEVICE` and no device admin since Android 11): the screen goes off and the next unlock needs the PIN, which unbinds this agent until then. Back on the wrist within the delay, nothing happens.
 * Android 11 also ends trust after 4 hours (`TrustManagerService`); kept as AOSP has it.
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

    override fun onCreate() {
        super.onCreate()
        setManagingTrust(true)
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
        when (state.reading(onWrist)) {
            WristAction.TRUST -> {
                // Back within the delay: the pending lock goes
                handler.removeCallbacks(lock)
                releaseWakeLock()
                grantTrust((application as? WristTextHost)?.onWristText() ?: "", 0, 0)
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
