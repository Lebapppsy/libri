package libri.core

import libri.core.reader.kelvinRgb
import libri.core.reader.warmthColor
import libri.core.reader.warmthKelvin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** reader-core.test.ts, "night light". */
class WarmthTest {
    @Test fun movesFromDaylightToAWarmWhiteEvenlyInMireds() {
        assertEquals(6500, warmthKelvin(0.0))
        assertEquals(2900, warmthKelvin(100.0))
        assertTrue(warmthKelvin(50.0) > 3800)
        assertTrue(warmthKelvin(50.0) < 4300)
        val c = kelvinRgb(6500)
        assertEquals(255, c[0])
        assertTrue(c[1] > 250)
        assertTrue(c[2] > 245)
        assertTrue(kelvinRgb(2900)[2] < 120)
        assertNull(warmthColor(0.0))
        assertEquals(0xFFFFAE67.toInt(), warmthColor(100.0)) // rgb(255 174 103)
    }
}
