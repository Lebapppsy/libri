package libri.core

import libri.core.reader.NightPicture
import libri.core.reader.PictureKind
import libri.core.reader.nightPicture
import libri.core.reader.pictureKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** The case of test/book-tweaks.test.ts "night-safe pictures" about pictureKind. */
class PictureKindTest {
    private fun pixels(vararg runs: Pair<Int, Int>): IntArray {
        val out = ArrayList<Int>()
        for ((count, argb) in runs) repeat(count) { out.add(argb) }
        return out.toIntArray()
    }

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val gray = 0xFF808080.toInt()
    private val clear = 0x00000000
    private val red = 0xFFC8281E.toInt()

    @Test fun tellsLineArtOnWhiteOrOnNothingFromAPhoto() {
        // A drawing: white paper, black lines.
        assertEquals(PictureKind.INK, pictureKind(pixels(800 to white, 200 to black)))
        // Black letters on nothing.
        assertEquals(PictureKind.INK, pictureKind(pixels(600 to clear, 400 to black)))
        // White on nothing already shows by night: left alone (dimmed only).
        assertEquals(PictureKind.PHOTO, pictureKind(pixels(600 to clear, 400 to white)))
        // Grays (a photo in black and white) and colors are photos.
        assertEquals(PictureKind.PHOTO, pictureKind(pixels(500 to white, 500 to gray)))
        assertEquals(PictureKind.PHOTO, pictureKind(pixels(800 to white, 200 to red)))
        assertEquals(PictureKind.PHOTO, pictureKind(pixels(100 to clear)))
    }

    @Test fun makesEveryPictureSafeOnADarkPage() {
        val cream = 0xFFF5EBDC.toInt()
        val blue = 0xFF3060C0.toInt()
        val mid = 0xFF8A7A6A.toInt()
        // Line art stays line art.
        assertEquals(NightPicture.INK, nightPicture(pixels(800 to white, 200 to black)))
        // An ornament: heavy black scrollwork on cream, more black than cream (a chapter head).
        assertEquals(NightPicture.INK, nightPicture(pixels(350 to cream, 650 to black)))
        // A diagram on white, in color: turned round.
        assertEquals(NightPicture.INVERT, nightPicture(pixels(700 to white, 150 to blue, 150 to black)))
        // A photo: dimmed.
        assertEquals(NightPicture.DIM, nightPicture(pixels(300 to mid, 300 to gray, 200 to red, 200 to cream)))
        // A dark picture, white on black: dimmed, not made a light block.
        assertEquals(NightPicture.DIM, nightPicture(pixels(900 to black, 100 to white)))
    }

    @Test fun aThinDoubleRuleIsDrawnInTheInk() {
        // A chapter's rule as a picture, read whole, which must stay doubled and not turn white on a dark page: 550 by
        // 8 px, a thick dark line, a gray edge, three light rows, a thin dark line. More dark than
        // light, so it is no line art by day; on a dark page it takes the text color, not turned round into white lines.
        fun row(luminance: Int) = 550 to (0xFF000000.toInt() or (luminance * 0x010101))
        val rule = pixels(row(0), row(0), row(0), row(167), row(246), row(255), row(230), row(69))
        assertEquals(PictureKind.PHOTO, pictureKind(rule))
        assertEquals(NightPicture.INK, nightPicture(rule))
        // Its twin, 7 rows: a thin line above, a thick one below.
        assertEquals(NightPicture.INK, nightPicture(pixels(row(0), row(188), row(255), row(248), row(69), row(0), row(0))))
    }
}
