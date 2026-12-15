package libri.core

import libri.core.reader.INK_KINDS
import libri.core.reader.INK_LABELS
import libri.core.reader.InkKind
import libri.core.reader.LAB_INKS
import libri.core.reader.LabPage
import libri.core.reader.inkOpacity
import libri.core.reader.labInkFor
import libri.core.reader.labPageOf
import libri.core.reader.parseInk
import libri.core.reader.readableOpacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lab inks. */
class LabInksTest {
    @Test fun theTwoComeOnTheWheelAfterTheOldOnesAndAreReadBack() {
        assertEquals(listOf("None", "Press", "Carbon", "Aged", "Graphite", "Fountain"), INK_LABELS.values.toList())
        assertEquals(listOf("press", "carbon", "faded", "typed", "worn"), INK_KINDS)
        for (id in listOf("typed", "worn")) assertEquals(id, parseInk(id, "none"))
        // Chalk was dropped: a theme that had it reads as Typed.
        assertEquals("typed", parseInk("chalk", "none"))
        assertNull(labInkFor(InkKind.PRESS, LabPage.LIGHT, 1.0))
    }

    @Test fun aPageIsLightDarkOrTrueBlackByItsOwnColor() {
        assertEquals(LabPage.BLACK, labPageOf("#000000", true))
        assertEquals(LabPage.BLACK, labPageOf("#0b0b0b", false))
        assertEquals(LabPage.DARK, labPageOf("#0c0c0c", true))
        assertEquals(LabPage.DARK, labPageOf("#1b1a18", false))
        assertEquals(LabPage.LIGHT, labPageOf("#f3f0ea", true))
        // Luminance 0.18 is about #767676.
        assertEquals(LabPage.DARK, labPageOf("#707070", false))
        assertEquals(LabPage.LIGHT, labPageOf("#7a7a7a", true))
        assertEquals(LabPage.DARK, labPageOf("not a color", true))
        assertEquals(LabPage.LIGHT, labPageOf("not a color", false))
    }

    @Test fun eachInkHasThreeSetsOfItsOwn() {
        val typed = LAB_INKS.getValue(InkKind.TYPED)
        assertEquals(listOf(1.6, 0.95, 0.95), listOf(typed.day, typed.night, typed.black).map { it.strength })
        assertEquals(listOf(0.0, 0.10, 0.10), listOf(typed.day, typed.night, typed.black).map { it.body })
        assertEquals(listOf(0.0, 0.52, 0.52), listOf(typed.day, typed.night, typed.black).map { it.floor })
        assertEquals(listOf(0.35, 0.18, 0.10), listOf(typed.day, typed.night, typed.black).map { it.softness })
        assertEquals(listOf(0.39, 0.12, 0.0), listOf(typed.day, typed.night, typed.black).map { it.bleed })
        assertEquals(listOf(-0.45, -0.35, -0.35), listOf(typed.day, typed.night, typed.black).map { it.weight })
        val worn = LAB_INKS.getValue(InkKind.WORN)
        assertEquals(listOf(0.67, 0.50, 0.0), listOf(worn.day, worn.night, worn.black).map { it.dent })
        assertEquals(listOf(0.0, 0.80, 1.0), listOf(worn.day, worn.night, worn.black).map { it.carved })
        assertEquals(0.04, worn.day.fixedRatio, 0.0)
        assertEquals(0.0, worn.night.fixedRatio, 0.0)
        // At 1 as written, but for the grip of the paper, all of it only at Strength 100.
        assertEquals(typed.day.copy(grip = typed.day.grip * 0.6), labInkFor(InkKind.TYPED, LabPage.LIGHT, 1.0))
        assertEquals(typed.night.copy(grip = typed.night.grip * 0.6), labInkFor(InkKind.TYPED, LabPage.DARK, 1.0))
        assertEquals(typed.black.copy(grip = typed.black.grip * 0.6), labInkFor(InkKind.TYPED, LabPage.BLACK, 1.0))
    }

    @Test fun fountainByNightKeepsItsLettersWhole() {
        // By night its grain read as specks on the letters: there the ink holds most of each letter, barely grainy.
        val worn = LAB_INKS.getValue(InkKind.WORN)
        for (l in listOf(worn.night, worn.black)) {
            assertTrue("dryness ${l.dryness}", l.dryness <= 0.35)
            assertTrue("floor ${l.floor}", l.floor >= 0.8)
        }
        // By day it is as it was made.
        assertEquals(0.80, worn.day.dryness, 0.0)
    }

    @Test fun onTrueBlackAllTheLightStaysInsideTheLetters() {
        // No bleed, no dent beside the letter; crisp edges; a floor and a low body.
        for ((id, set) in LAB_INKS) {
            val b = set.black
            assertEquals(id, 0.0, b.bleed, 0.0)
            assertEquals(id, 0.0, b.dent, 0.0)
            assertTrue(id, b.softness <= 0.10)
            assertTrue(id, b.floor >= 0.5 && b.body <= 0.2)
            assertTrue(id, b != set.night)
        }
    }

    @Test fun theAmountGrowsWhatMakesItUnevenNotHowMuchInkALetterHolds() {
        val half = labInkFor(InkKind.TYPED, LabPage.DARK, 0.5)!!
        val night = LAB_INKS.getValue(InkKind.TYPED).night
        assertEquals(night.dryness * 0.5, half.dryness, 1e-9)
        assertEquals(night.weight * 0.5, half.weight, 1e-9)
        assertEquals(night.strength, half.strength, 0.0)
        assertEquals(night.body, half.body, 0.0)
        // Past 1 it grows slower, as the old inks' does, and the edge never softens past its own.
        assertEquals(night.dryness * 1.2, labInkFor(InkKind.TYPED, LabPage.DARK, 1.5)!!.dryness, 1e-9)
        val typed = LAB_INKS.getValue(InkKind.TYPED).black
        assertEquals(typed.softness, labInkFor(InkKind.TYPED, LabPage.BLACK, 5.0 / 3)!!.softness, 1e-9)
    }

    @Test fun isDrawnAtFullStrengthHeldReadable() {
        val t = libri.core.reader.parseSettings(emptyMap<String, Any?>()).let { s -> libri.core.reader.themeOf(s).theme }.copy(ink = InkKind.TYPED, textOpacity = 100)
        assertEquals(readableOpacity(t.fg, t.bg, 1.0), inkOpacity(t, false), 1e-3)
        assertTrue(inkOpacity(t, false) > 0.99)
    }
}
