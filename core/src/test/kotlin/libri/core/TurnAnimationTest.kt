package libri.core

import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.TurnAnimation
import libri.core.reader.parseSettings
import libri.core.reader.settingsRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** How a book's page moves as it turns: Slide, Curl or None. */
class TurnAnimationTest {
    @Test fun slidesUntilAnotherIsChosen() {
        assertEquals(TurnAnimation.SLIDE, DEFAULT_SETTINGS.turnAnimation)
        assertEquals(TurnAnimation.SLIDE, parseSettings(emptyMap<String, Any?>()).turnAnimation)
        assertEquals(TurnAnimation.SLIDE, parseSettings(null).turnAnimation)
    }

    @Test fun keepsEachChoiceAndReadsAnUnknownOneAsSlide() {
        for (a in TurnAnimation.VALUES) {
            val saved = DEFAULT_SETTINGS.copy(turnAnimation = a).toJson()
            assertEquals(a, saved["turnAnimation"])
            assertEquals(a, parseSettings(saved).turnAnimation)
        }
        assertEquals(listOf("slide", "curl", "none"), TurnAnimation.VALUES)
        assertEquals(TurnAnimation.SLIDE, parseSettings(mapOf("turnAnimation" to "flip")).turnAnimation)
        assertEquals(TurnAnimation.SLIDE, parseSettings(mapOf("turnAnimation" to 2)).turnAnimation)
    }

    // Over and Fade are gone: a page saved turning one of them slides.
    @Test fun readsTheOverAndFadeOfOlderVersionsAsSlide() {
        assertEquals(TurnAnimation.SLIDE, parseSettings(mapOf("turnAnimation" to "over")).turnAnimation)
        assertEquals(TurnAnimation.SLIDE, parseSettings(mapOf("turnAnimation" to "fade")).turnAnimation)
    }

    // Pages turn sideways only: the up-and-down choice is gone, and a stored one goes at the next save.
    @Test fun keepsNoWayOfTurningAndLetsAStoredOneGo() {
        val old = DEFAULT_SETTINGS.toJson() + mapOf("pageTurn" to "vertical", "turnAnimation" to "curl")
        val written = settingsRecord(parseSettings(old), old)
        assertFalse("pageTurn" in written)
        assertEquals("curl", written["turnAnimation"])
        // An older version's 'scroll' way still brings scrolled text over.
        assertEquals(true, parseSettings(mapOf("pageTurn" to "scroll")).scrollText)
    }
}
