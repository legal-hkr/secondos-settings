package sh.hnet.watch.settings.system

import android.app.admin.DevicePolicyManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
 * - taken off: trust revoked and the watch locked at once (`DevicePolicyManager.lockNow`, with `LOCK_DEVICE` and no device admin since Android 11): the screen goes off and the next unlock needs the PIN, which unbinds this agent until then.
 * Android 11 also ends trust after 4 hours (`TrustManagerService`); kept as AOSP has it.
 */
class OnBodyTrustAgent : TrustAgentService(), SensorEventListener {
    private val state = WristState()
    private var sensors: SensorManager? = null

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
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        // 1.0 on the wrist, 0.0 off it (Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
        when (state.reading(event.values[0] != 0f)) {
            WristAction.TRUST -> grantTrust((application as? WristTextHost)?.onWristText() ?: "", 0, 0)
            WristAction.LOCK -> {
                revokeTrust()
                getSystemService(DevicePolicyManager::class.java).lockNow()
            }
            WristAction.NONE -> Unit
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val TAG = "OnBodyTrustAgent"
    }
}
