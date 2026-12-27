package libri.core.platform

/** One way a display can run: its size in px and how many times a second it draws. */
class ScreenMode(val width: Int, val height: Int, val rate: Float)

/**
 * The fastest rate the display has at the size it runs at now (120 or 144 on the phones that have it), or null when
 * there is none faster than the plain 60: then nothing is asked. A mode of another size is never picked: changing to it
 * would blink, and on a foldable it can be the other screen's.
 */
fun fastestRate(modes: List<ScreenMode>, width: Int, height: Int): Float? =
    modes.filter { it.width == width && it.height == height }.maxOfOrNull { it.rate }?.takeIf { it > 61f }
