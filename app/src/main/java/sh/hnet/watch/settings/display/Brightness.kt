package sh.hnet.watch.settings.display

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Brightness's steps (SPEC §3.3, as the launcher's brightness screen). */
const val BRIGHTNESS_STEPS = 10

// The gamma curve of Android's brightness slider (SettingsLib BrightnessUtils, AOSP, Apache-2.0), as the launcher's: equal
// steps for the eye become steps of the screen's brightness setting.
private const val R = 0.5f
private const val A = 0.17883277f
private const val B = 0.28466892f
private const val C = 0.55991073f

/**
 * The brightness setting's steps (SPEC §3.3): manual brightness on the launcher's curve between the framework's [min] and [max] (`config_screenBrightnessSetting*`); automatic brightness's adjustment, step s giving (s − 5) / 5. Pure.
 */
class BrightnessCurve(private val min: Int, private val max: Int) {
    /** The setting's value (0–255) as a step, 1..[BRIGHTNESS_STEPS]. */
    fun step(value: Int): Int = (linearToGamma(value) * BRIGHTNESS_STEPS).roundToInt().coerceIn(1, BRIGHTNESS_STEPS)

    /** A step as the setting's value. */
    fun value(step: Int): Int = gammaToLinear(step.coerceIn(1, BRIGHTNESS_STEPS) / BRIGHTNESS_STEPS.toFloat())

    private fun gammaToLinear(gamma: Float): Int {
        val ret = if (gamma <= R) (gamma / R) * (gamma / R) else exp((gamma - C) / A) + B
        return (min + (max - min) * (ret / 12f)).roundToInt().coerceIn(min, max)
    }

    private fun linearToGamma(value: Int): Float {
        val normalized = (value - min).toFloat() / (max - min) * 12f
        val ret = if (normalized <= 1f) sqrt(normalized.coerceAtLeast(0f)) * R else A * ln(normalized - B) + C
        return ret.coerceIn(0f, 1f)
    }

    companion object {
        /** Automatic brightness's adjustment (−1..1) as a step: −0.8 is 1, 0 (Android's default) is 5, 1 is 10. */
        fun adjustmentStep(adjustment: Float): Int = (adjustment * 5 + 5).roundToInt().coerceIn(1, BRIGHTNESS_STEPS)

        fun adjustment(step: Int): Float = (step.coerceIn(1, BRIGHTNESS_STEPS) - 5) / 5f

        /** The offset shown for a step: "−4" … "0" … "+5" (a typographic minus). */
        fun offsetText(step: Int): String = when (val offset = step - 5) {
            0 -> "0"
            in 1..BRIGHTNESS_STEPS -> "+$offset"
            else -> "−${-offset}"
        }
    }
}

/** Screen timeout's choices (SPEC §3.3), ms. */
val TIMEOUTS = listOf(10_000, 15_000, 30_000, 60_000)

/** Font scales and their names' order (SPEC §3.3). */
val FONT_SCALES = listOf(0.94f, 1.0f, 1.06f, 1.12f, 1.18f, 1.24f)

/** The scale's step: the nearest of [FONT_SCALES]. */
fun fontStep(scale: Float): Int = FONT_SCALES.indices.minBy { kotlin.math.abs(FONT_SCALES[it] - scale) }
