package libri.core

import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.halfTheme
import libri.core.reader.isNightHalf
import libri.core.reader.parseSettings
import libri.core.reader.themeOf
import libri.core.reader.withHalf
import libri.core.reader.withHalfColors
import libri.core.reader.withHalfLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two reading themes, Day and Night, with colors the reader sets. */
class TwoThemesTest {
    @Test fun aColorMakesTheHalfTheReadersOwnAndKeepsItOnThePage() {
        val s = withHalf(DEFAULT_SETTINGS, night = false)
        val before = halfTheme(s, false)
        val next = withHalfColors(s, night = false, bg = "#f0e8d8")
        assertEquals("day", next.dayTheme)
        assertEquals("day", next.theme)
        assertEquals("#f0e8d8", halfTheme(next, false).bg)
        assertEquals(before.fg, halfTheme(next, false).fg)
        assertEquals(s.nightTheme, next.nightTheme)
    }

    @Test fun theNightIsChangedWithoutLeavingTheDay() {
        val s = withHalf(DEFAULT_SETTINGS, night = false)
        val next = withHalfColors(s, night = true, fg = "#c8c0b0")
        assertEquals("night", next.nightTheme)
        assertFalse(isNightHalf(next))
        assertTrue(isNightHalf(withHalf(next, night = true)))
        assertEquals("#c8c0b0", halfTheme(next, true).fg)
    }

    @Test fun theReadersThemesAreKept() {
        val next = withHalfColors(withHalfColors(DEFAULT_SETTINGS, false, bg = "#ffffff"), true, bg = "#101010")
        val back = parseSettings(next.toJson())
        assertEquals("#ffffff", halfTheme(back, false).bg)
        assertEquals("#101010", halfTheme(back, true).bg)
    }

    @Test fun aPaperIsAlwaysDrawnWhole() {
        // A paper has no strength of its own any more: one saved at 40 reads as one at 100, and one at 0 keeps its paper.
        fun stored(strength: Int) = parseSettings(mapOf(
            "theme" to "mine",
            "themes" to listOf(mapOf("id" to "mine", "name" to "Mine", "bg" to "#f1ebdd", "fg" to "#3f362b", "paper" to "laid", "paperStrength" to strength)),
        ))
        assertEquals(themeOf(stored(100)), themeOf(stored(40)))
        assertEquals("laid", themeOf(stored(0)).theme.paper)
    }

    @Test fun eachHalfKeepsItsOwnPaperAndInk() {
        val s = withHalf(DEFAULT_SETTINGS, night = false)
        val day = withHalfLook(s, night = false, paper = "laid", ink = "press", vignette = 40)
        assertEquals("day", day.theme)
        assertEquals(listOf("laid", "press", "40"), halfTheme(day, false).let { listOf(it.paper, it.ink, it.vignette.toString()) })
        // The night is left as it was, and its colors with it.
        assertEquals(halfTheme(s, true), halfTheme(day, true))
        assertEquals(halfTheme(s, false).bg, halfTheme(day, false).bg)
        val night = withHalfLook(day, night = true, paper = "dusk", paperScale = 20, ink = "carbon")
        val t = halfTheme(night, true)
        assertEquals(listOf("dusk", "carbon"), listOf(t.paper, t.ink))
        assertEquals(50, t.paperScale)
        // Up to 200, held there; a size stored when the slider went further reads as the largest.
        assertEquals(200, halfTheme(withHalfLook(night, true, paperScale = 900), true).paperScale)
        assertEquals(200, halfTheme(libri.core.reader.parseSettings(withHalfLook(night, true, paperScale = 700).toJson()), true).paperScale)
        assertEquals(160, halfTheme(libri.core.reader.parseSettings(withHalfLook(night, true, paperScale = 160).toJson()), true).paperScale)
        assertFalse(isNightHalf(night))
        // An unknown paper or ink leaves the one there; a paper of an older version reads as the one that took its place.
        assertEquals("laid", halfTheme(withHalfLook(night, false, paper = "quire"), false).paper)
        assertEquals("press", halfTheme(withHalfLook(night, false, ink = "quill"), false).ink)
        val back = parseSettings(night.toJson())
        assertEquals(listOf("laid", "press"), halfTheme(back, false).let { listOf(it.paper, it.ink) })
        assertEquals(listOf("dusk", "carbon"), halfTheme(back, true).let { listOf(it.paper, it.ink) })
    }
}
