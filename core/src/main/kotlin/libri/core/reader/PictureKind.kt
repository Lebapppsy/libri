package libri.core.reader

/**
 * What a book's picture is: line art takes the page's text color with its paper see-through, so a drawing shows on a
 * dark page and an ornament's white box does not sit on a cream one; a photo is left as it is.
 */
object PictureKind {
    const val INK = "ink"
    const val PHOTO = "photo"
}

/** A picture's kind from a small ARGB sample: ink when white or see-through with dark marks and hardly any color. */
fun pictureKind(argb: IntArray): String {
    var pixels = 0
    var transparent = 0
    var light = 0
    var dark = 0
    var colorful = 0
    for (p in argb) {
        pixels++
        if ((p ushr 24) < 26) {
            transparent++
            continue
        }
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        if (maxOf(r, g, b) - minOf(r, g, b) > 48) colorful++
        val luminance = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255
        if (luminance > 0.85) light++ else if (luminance < 0.3) dark++
    }
    val opaque = pixels - transparent
    if (opaque == 0) return PictureKind.PHOTO
    val colorShare = colorful.toDouble() / opaque
    if (transparent.toDouble() / pixels > 0.3) return if (dark.toDouble() / opaque > 0.5 && colorShare < 0.15) PictureKind.INK else PictureKind.PHOTO
    val midShare = (opaque - light - dark).toDouble() / opaque
    return if (colorShare < 0.08 && midShare < 0.3 && light.toDouble() / opaque > 0.5) PictureKind.INK else PictureKind.PHOTO
}

/** How a picture is drawn on a dark page, so a white or cream one does not glare. */
object NightPicture {
    /** In the text color, its light ground see-through: line art, or a two-tone picture on a light ground. */
    const val INK = "ink"
    /** Its lights and darks turned round, its hues kept: a drawing, a diagram or a scan on white. */
    const val INVERT = "invert"
    /** Dimmed: a photo, or a picture already dark. */
    const val DIM = "dim"
}

/** A NightPicture for a small ARGB sample. */
fun nightPicture(argb: IntArray): String {
    if (pictureKind(argb) == PictureKind.INK) return NightPicture.INK
    var pixels = 0
    var light = 0
    var dark = 0
    var colorful = 0
    for (p in argb) {
        if ((p ushr 24) < 26) continue
        pixels++
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        if (maxOf(r, g, b) - minOf(r, g, b) > 48) colorful++
        val luminance = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255
        if (luminance > 0.7) light++ else if (luminance < 0.3) dark++
    }
    if (pixels == 0) return NightPicture.DIM
    val lightShare = light.toDouble() / pixels
    val midShare = (pixels - light - dark).toDouble() / pixels
    val colorShare = colorful.toDouble() / pixels
    // Two tones, hardly any color, a light ground showing: an ornament, an engraving, a woodcut.
    if (colorShare < 0.12 && midShare < 0.3 && lightShare >= 0.25) return NightPicture.INK
    // Mostly light with few in-between tones: a drawing or a diagram on white, a scanned page.
    if (lightShare > 0.45 && midShare < 0.45) return NightPicture.INVERT
    return NightPicture.DIM
}
