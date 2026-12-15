package libri.core

import libri.core.reader.InkKind
import libri.core.reader.dentOn
import libri.core.reader.PAPER_KINDS
import libri.core.reader.inkAmount
import libri.core.reader.inkFor
import libri.core.reader.PaperKind
import libri.core.reader.TileKind
import libri.core.reader.paperLayers
import libri.core.reader.sheetNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What every paper gives an ink. */
class SheetNumbersTest {
    @Test fun everyPaperGivesTheInkAToothAThirstAndAGive() {
        for (paper in PAPER_KINDS) {
            val n = sheetNumbers(paper)
            assertTrue(paper, n.tooth in 0.0..1.0 && n.thirst in 0.0..1.0 && n.give in 0.0..1.0)
        }
        // Plain gives no tooth; the image papers keep the thirst the lab inks were tuned on, and their full tooth.
        assertEquals(0.0, sheetNumbers("none").tooth, 0.0)
        assertEquals(0.60, sheetNumbers(PaperKind.PAPYRUS).thirst, 1e-9)
        assertEquals(0.20, sheetNumbers(PaperKind.FIBER).thirst, 1e-9)
        assertEquals(0.45, sheetNumbers(PaperKind.PIQUE).thirst, 1e-9)
        // Felt drinks more than Onionskin, and takes an impression more.
        assertTrue(sheetNumbers(PaperKind.PRESS).thirst > sheetNumbers(PaperKind.ONION).thirst)
        assertTrue(sheetNumbers(PaperKind.PRESS).give > sheetNumbers(PaperKind.ONION).give)
    }

    @Test fun aPressedLetterDentsASoftSheetMoreThanAHardOne() {
        // The dent times mix(0.4, 1.3, give), against Plain's, so on Plain it is the dent as tuned.
        assertEquals(1.0, dentOn(sheetNumbers("none").give), 1e-9)
        val felt = dentOn(sheetNumbers(PaperKind.PRESS).give)
        val fiber = dentOn(sheetNumbers(PaperKind.FIBER).give)
        // Worn on Felt bites deep; on Fiber it barely marks.
        assertTrue(felt > 1.5)
        assertTrue(fiber < 0.75)
        val order = listOf(PaperKind.FIBER, PaperKind.ONION, PaperKind.PAPYRUS, PaperKind.PIQUE, PaperKind.LAID, PaperKind.PRESS)
        assertEquals(order, order.sortedBy { dentOn(sheetNumbers(it).give) })
    }

    @Test fun theInkFeelsAsMuchToothAsThePaperShows() {
        // The paper's own tooth times its Strength's curve; at 100 the image papers read exactly as tuned, at 0 flat.
        assertEquals(1.0, sheetNumbers(PaperKind.PAPYRUS).tooth, 1e-9)
        assertEquals(0.55, sheetNumbers(PaperKind.PRESS).tooth, 1e-9)
    }

    @Test fun eachComputedPaperNamesTheOneLayerTheInkGrips() {
        // Step 2: a paper with several layers names the one whose height the ink grips; clouds and washes are not height.
        fun grips(paper: String, dark: Boolean = false) = paperLayers(paper, dark).filter { it.grip }
        assertEquals(TileKind.SURFACE, grips(PaperKind.PRESS).single().tile?.kind)
        assertEquals(TileKind.LAID, grips(PaperKind.LAID).single().tile?.kind)
        // Dusk is a gradient alone: nothing to grip, and no tooth.
        assertTrue(grips(PaperKind.DUSK).isEmpty())
        assertEquals(0.0, sheetNumbers(PaperKind.DUSK).tooth, 0.0)
        // Onionskin's fine tooth, not the clouds nor the words behind it; Grain its grain.
        assertEquals(TileKind.MOTTLE, grips(PaperKind.ONION, dark = true).single().tile?.kind)
        assertTrue(grips(PaperKind.ONION).single().tile!!.cells[0] > 100)
        assertEquals(TileKind.GRAIN, grips(PaperKind.GRAIN).single().tile?.kind)
        // The image papers' tile is their height already; Plain has none.
        assertTrue(grips(PaperKind.PAPYRUS).isEmpty() && grips("none").isEmpty())
    }

    @Test fun theOldInksGripThePaperByHowTheyWereMade() {
        // Step 5: Press pressed into the sheet, Carbon a dry waxy film, Aged cracked: how hard each meets the paper's height
        // (at Strength 100, the default).
        val full = inkAmount(100)
        assertEquals(0.30, inkFor(InkKind.PRESS, false, full).grip, 1e-9)
        assertEquals(0.60, inkFor(InkKind.CARBON, false, full).grip, 1e-9)
        assertEquals(0.40, inkFor(InkKind.FADED, false, full).grip, 1e-9)
        // By night too.
        for (ink in listOf(InkKind.PRESS, InkKind.CARBON, InkKind.FADED)) assertEquals(inkFor(ink, false, full).grip, inkFor(ink, true, full).grip, 1e-9)
    }
}
