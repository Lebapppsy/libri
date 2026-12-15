package libri.core.audio

import kotlin.math.floor
import kotlin.math.max

/** How far a held skip button goes, as shown while held: "+13s", "−13s", "+1m 5s". */
fun skipWords(seconds: Double, ahead: Boolean): String {
    val s = max(0L, floor(seconds).toLong())
    val h = s / 3600
    val m = (s % 3600) / 60
    val parts = listOf(if (h > 0) "${h}h" else "", if (m > 0) "${m}m" else "", if (s % 60 > 0 || s < 60) "${s % 60}s" else "").filter { it.isNotEmpty() }
    return (if (ahead) "+" else "−") + parts.joinToString(" ")
}
