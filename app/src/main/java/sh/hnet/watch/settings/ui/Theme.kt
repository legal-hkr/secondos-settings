package sh.hnet.watch.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import kotlin.math.pow

/**
 * A gray of the given tone (CIE L*, 0 black – 100 white): the chroma-0 tones the Material color algorithm gives
 * (the launcher SPEC §3.10, monochrome: Settings follows the launcher's palette, Settings SPEC §2). L* to relative luminance, then into sRGB.
 */
private fun tone(t: Double): Color {
    val fy = (t + 16.0) / 116.0
    val y = if (t > 8.0) fy.pow(3) else t / 903.2962962
    val v = y.toFloat().coerceIn(0f, 1f)
    return Color(v, v, v, 1f, ColorSpaces.LinearSrgb).convert(ColorSpaces.Srgb)
}

/**
 * The monochrome scheme (the launcher's; the palette from the face comes when the launcher shares it): the SPEC's tone mapping with every palette at
 * chroma 0; error roles stay Wear M3's (a red that still reads as error).
 */
private val monochromeScheme = ColorScheme(
    primary = tone(80.0),
    primaryDim = tone(70.0),
    primaryContainer = tone(30.0),
    onPrimary = tone(20.0),
    onPrimaryContainer = tone(90.0),
    secondary = tone(80.0),
    secondaryDim = tone(70.0),
    secondaryContainer = tone(30.0),
    onSecondary = tone(20.0),
    onSecondaryContainer = tone(90.0),
    tertiary = tone(80.0),
    tertiaryDim = tone(70.0),
    tertiaryContainer = tone(30.0),
    onTertiary = tone(20.0),
    onTertiaryContainer = tone(90.0),
    surfaceContainerLow = tone(10.0),
    surfaceContainer = tone(17.0),
    surfaceContainerHigh = tone(24.0),
    onSurface = tone(92.0),
    onSurfaceVariant = tone(78.0),
    outline = tone(58.0),
    outlineVariant = tone(32.0),
    background = tone(0.0),
    onBackground = tone(100.0),
)

@Composable
fun SettingsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = monochromeScheme, content = content)
}
