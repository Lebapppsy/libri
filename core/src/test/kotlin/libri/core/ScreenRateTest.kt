package libri.core

import libri.core.platform.ScreenMode
import libri.core.platform.fastestRate
import libri.core.reader.roomForTwo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRateTest {
    @Test fun theFastestAtThisSize() {
        val modes = listOf(ScreenMode(1916, 2160, 60f), ScreenMode(1916, 2160, 120f), ScreenMode(1080, 2520, 144f))
        assertEquals(120f, fastestRate(modes, 1916, 2160))
    }

    @Test fun nothingAskedOfAPlainScreen() {
        assertNull(fastestRate(listOf(ScreenMode(1080, 2400, 60.000004f)), 1080, 2400))
        assertNull(fastestRate(emptyList(), 1080, 2400))
    }

    @Test fun twoPagesOnlyWhereTheyFit() {
        // A tablet and a phone on their sides; not a foldable's nearly square screen, either way up, nor a phone upright.
        assertTrue(roomForTwo(2800, 1840))
        assertTrue(roomForTwo(3168, 1440))
        assertFalse(roomForTwo(2160, 1916))
        assertFalse(roomForTwo(1916, 2160))
        assertFalse(roomForTwo(1440, 3168))
        assertFalse(roomForTwo(0, 0))
    }
}
