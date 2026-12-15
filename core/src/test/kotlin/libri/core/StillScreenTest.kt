package libri.core

import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.halfTheme
import libri.core.reader.isNightHalf
import libri.core.reader.parseSettings
import libri.core.reader.withHalf
import libri.core.reader.withHalfLook
import libri.core.reader.withStillScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Screen › E-ink, the still screen: one switch. */
class StillScreenTest {
    @Test fun isOffAtFirstAndKeptWhenStored() {
        assertFalse(DEFAULT_SETTINGS.stillScreen)
        val on = withStillScreen(DEFAULT_SETTINGS, true)
        assertTrue(parseSettings(on.toJson()).stillScreen)
        assertFalse(parseSettings(mapOf("stillScreen" to "yes")).stillScreen)
    }

    @Test fun turnedOnTheDayReadsCleanInkOnAPlainWhitePageAndTheScreenIsNotKeptOn() {
        // A night page with a paper and an ink, read now, the screen kept on.
        val s = withHalf(withHalfLook(withHalfLook(DEFAULT_SETTINGS, false, paper = "laid", ink = "press"), true, paper = "dusk", ink = "carbon"), night = true)
            .copy(keepScreenOn = true, uiNight = true)
        val on = withStillScreen(s, true)
        val day = halfTheme(on, false)
        assertEquals(listOf("none", "none"), listOf(day.paper, day.ink))
        assertEquals(listOf("#fbfbf8", "#1d1e21", "100"), listOf(day.bg, day.fg, "${day.textOpacity}"))
        assertFalse(isNightHalf(on))
        assertEquals(false, on.uiNight)
        assertFalse(on.keepScreenOn)
        // The night is left as it was, to choose again.
        assertEquals(halfTheme(s, true), halfTheme(on, true))
        // Turned off, only the switch changes.
        val off = withStillScreen(on, false)
        assertEquals(on.copy(stillScreen = false), off)
    }
}
