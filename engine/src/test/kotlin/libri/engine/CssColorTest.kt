package libri.engine

import libri.engine.css.CssParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** The colors a book's CSS writes, read as ARGB. */
class CssColorTest {
    private fun hex(v: Int?) = v?.let { "%08X".format(it) }

    @Test fun readsTheColorFormsBooksWrite() {
        // A full share is the full channel (not 254: 100 × 2.55 rounded down).
        assertEquals("FFFFFFFF", hex(CssParser.color("rgb(100%, 100%, 100%)")))
        assertEquals("FF808080", hex(CssParser.color("rgb(50%, 50%, 50%)")))
        // The space form with a slash before the alpha, which may be a share.
        assertEquals("80000000", hex(CssParser.color("rgb(0 0 0 / 50%)")))
        assertEquals("80000000", hex(CssParser.color("rgba(0, 0, 0, 0.5)")))
        // Four and eight hex digits carry an alpha at the end.
        assertEquals("88112233", hex(CssParser.color("#1238")))
        assertEquals("44112233", hex(CssParser.color("#11223344")))
        // hsl() and hsla(), the hue in degrees.
        assertEquals("FFFF0000", hex(CssParser.color("hsl(0, 100%, 50%)")))
        assertEquals("FF00FF00", hex(CssParser.color("hsl(120deg 100% 50%)")))
        assertEquals("800000FF", hex(CssParser.color("hsla(240, 100%, 50%, 0.5)")))
        assertEquals("FF808080", hex(CssParser.color("hsl(0, 0%, 50%)")))
    }
}
