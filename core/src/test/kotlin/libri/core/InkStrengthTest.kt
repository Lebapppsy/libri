package libri.core

import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.InkKind
import libri.core.reader.LAB_INKS
import libri.core.reader.LabPage
import libri.core.reader.halfTheme
import libri.core.reader.inkAmount
import libri.core.reader.inkFor
import libri.core.reader.inkOpacity
import libri.core.reader.labInkFor
import libri.core.reader.parseSettings
import libri.core.reader.parseThemes
import libri.core.reader.withHalf
import libri.core.reader.withHalfLook
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ink's own Strength, as the paper has its own. */
class InkStrengthTest {
    @Test fun eachHalfKeepsItsOwnInkStrengthStoredAsThePapersIs() {
        val s = withHalf(DEFAULT_SETTINGS, night = false)
        // Its default is 100, the look of today.
        assertEquals(listOf(100, 100), listOf(halfTheme(s, false).inkStrength, halfTheme(s, true).inkStrength))
        val day = withHalfLook(s, night = false, ink = InkKind.PRESS, inkStrength = 40)
        assertEquals(40, halfTheme(day, false).inkStrength)
        assertEquals(100, halfTheme(day, true).inkStrength)
        // Held between 0 and 100.
        assertEquals(0, halfTheme(withHalfLook(day, false, inkStrength = -5), false).inkStrength)
        assertEquals(100, halfTheme(withHalfLook(day, false, inkStrength = 140), false).inkStrength)
        // Kept when the settings are stored and read again.
        assertEquals(40, halfTheme(parseSettings(day.toJson()), false).inkStrength)
    }

    @Test fun anInkIsNotDimmedByCleanInksOpacity() {
        // A text opacity stored by an older Libri or the old app does not dim an ink.
        val t = halfTheme(DEFAULT_SETTINGS, false).copy(ink = InkKind.PRESS)
        for (ink in listOf(InkKind.PRESS, InkKind.TYPED)) {
            assertEquals(inkOpacity(t.copy(ink = ink, textOpacity = 100), false), inkOpacity(t.copy(ink = ink, textOpacity = 50), false), 1e-9)
        }
    }

    @Test fun aStoredThemeKeepsItsStrengthOneWithoutReadsAs100() {
        val themes = parseThemes(
            listOf(
                mapOf("id" to "a", "name" to "A", "bg" to "#f1ebdd", "fg" to "#3f362b", "ink" to "press", "inkStrength" to 35),
                mapOf("id" to "b", "name" to "B", "bg" to "#f1ebdd", "fg" to "#3f362b", "ink" to "press"),
                mapOf("id" to "c", "name" to "C", "bg" to "#f1ebdd", "fg" to "#3f362b", "ink" to "press", "inkStrength" to 250),
                mapOf("id" to "d", "name" to "D", "bg" to "#f1ebdd", "fg" to "#3f362b", "ink" to "press", "inkStrength" to "much"),
            ),
        ).drop(4)
        assertEquals(listOf(35, 100, 100, 100), themes.map { it.inkStrength })
    }

    @Test fun theStrengthScalesHowHardTheInkGripsThePaperAllOfItAt100() {
        // At 100, the default, each ink grips as written: nothing tuned moves until the number is moved.
        for (dark in listOf(false, true)) {
            assertEquals(0.30, inkFor(InkKind.PRESS, dark, inkAmount(100)).grip, 1e-9)
            assertEquals(0.15, inkFor(InkKind.PRESS, dark, inkAmount(50)).grip, 1e-9)
            assertEquals(0.60 * 0.2, inkFor(InkKind.CARBON, dark, inkAmount(20)).grip, 1e-9)
            assertEquals(0.0, inkFor(InkKind.FADED, dark, inkAmount(0)).grip, 0.0)
        }
        // The lab inks the same.
        val typed = LAB_INKS.getValue(InkKind.TYPED)
        assertEquals(typed.day.grip, labInkFor(InkKind.TYPED, LabPage.LIGHT, inkAmount(100))!!.grip, 1e-9)
        assertEquals(typed.night.grip / 2, labInkFor(InkKind.TYPED, LabPage.DARK, inkAmount(50))!!.grip, 1e-9)
        assertEquals(0.0, labInkFor(InkKind.WORN, LabPage.LIGHT, 0.0)!!.grip, 0.0)
    }
}
