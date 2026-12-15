package libri.core

import libri.core.reader.luminance

/** WCAG contrast ratio between two #rrggbb colors, for the tests that hold the looks to it. */
fun contrast(a: String, b: String): Double {
    val la = luminance(a)
    val lb = luminance(b)
    val hi = if (lb > la) lb else la
    val lo = if (lb > la) la else lb
    return (hi + 0.05) / (lo + 0.05)
}
