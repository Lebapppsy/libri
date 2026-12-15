package libri.app

import libri.app.kit.Palette
import libri.app.kit.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The look's two halves (kit/Style): Style.of picks the day's or the night's, the night lights no pixel an OLED screen
 * keeps off, a half with no shadow shows a part that is on by its box, and switching halves moves nothing.
 */
class StyleTest {
    @Test fun ofDarkGivesTheNightsHalfAndOtherwiseTheDays() {
        assertSame(Style.night, Style.of(true))
        assertSame(Style.day, Style.of(false))
        assertNotEquals(Style.day, Style.night)
    }

    @Test fun byNightTheSurfaceIsBlackWithNoGrainAndNoShadow() {
        val night = Style.night
        assertEquals(0xFF000000.toInt(), night.nightSurface)
        assertEquals(0xFF000000.toInt(), Palette.styled(Palette.NIGHT, night).surface)
        assertEquals(0f, night.grain)
        assertTrue("a shadow by night", night.distance == 0f || night.shade == 0f)
    }

    @Test fun aHalfThatCastsNoShadowBoxesAPartThatIsOn() {
        // With no shadow and no well, a part pressed in because it is on would look like one that is off.
        for ((name, s) in listOf("day" to Style.day, "night" to Style.night)) {
            val shadow = s.distance > 0f && s.shade > 0f
            val sinks = s.wells > 0f && shadow
            if (!sinks) assertTrue("$name: no shadow, no box", s.boxOn)
        }
    }

    @Test fun switchingHalvesMovesNothing() {
        // Day and night are one look: where the bars, boxes and the dictionary card stand, and their shapes, are the same.
        val day = Style.day
        val night = Style.night
        assertEquals(day.corners, night.corners)
        assertEquals(day.round, night.round)
        assertEquals(day.outline, night.outline)
        assertEquals(day.flatKeys, night.flatKeys)
        assertEquals(day.separators, night.separators)
        assertEquals(day.boxedTop, night.boxedTop)
        assertEquals(day.floatingBars, night.floatingBars)
        assertEquals(day.dictionaryAtFoot, night.dictionaryAtFoot)
        assertEquals(day.pageBoxes, night.pageBoxes)
        assertEquals(day.coverOutline, night.coverOutline)
    }
}
