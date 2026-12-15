package libri.core.reader

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * The night light as a color temperature: every color is multiplied by a white moved from daylight towards
 * candlelight, so dark pages stay dark and only their light warms.
 */

private const val NEUTRAL_K = 6500.0

/** Warm, but text keeps its contrast. */
private const val WARMEST_K = 2900.0

/** The temperature for a slider level (0 off, 100 warmest), in even mired steps, as the eye sees warmth change. */
fun warmthKelvin(level: Double): Int {
    val warmth = (level / 100).coerceIn(0.0, 1.0)
    val mired = 1e6 / NEUTRAL_K + warmth * (1e6 / WARMEST_K - 1e6 / NEUTRAL_K)
    return (1e6 / mired / 50).roundToInt() * 50
}

/** The color of a black body at `kelvin` (a curve fit), as 0..255 RGB. */
fun kelvinRgb(kelvin: Int): IntArray {
    val t = kelvin / 100.0
    fun clamp(v: Double) = v.coerceIn(0.0, 255.0).roundToInt()
    val r = if (t <= 66) 255.0 else 329.698727446 * (t - 60).pow(-0.1332047592)
    val g = if (t <= 66) 99.4708025861 * ln(t) - 161.1195681661 else 288.1221695283 * (t - 60).pow(-0.0755148492)
    val b = if (t >= 66) 255.0 else if (t <= 19) 0.0 else 138.5177312231 * ln(t - 10) - 305.0447927307
    return intArrayOf(clamp(r), clamp(g), clamp(b))
}

/** The multiply color for a slider level as opaque ARGB, or null when off. */
fun warmthColor(level: Double): Int? {
    if (level <= 0) return null
    val (r, g, b) = kelvinRgb(warmthKelvin(level))
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
