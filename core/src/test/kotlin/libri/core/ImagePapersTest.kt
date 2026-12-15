package libri.core

import libri.core.reader.PAPER_LABELS
import libri.core.reader.PaperOptions
import libri.core.reader.PaperTexture
import libri.core.reader.isNearBlack
import libri.core.reader.paperLayers
import libri.core.reader.parsePaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The image papers: image tiles, by day, by night and on black. */
class ImagePapersTest {
    private fun texture(kind: String, dark: Boolean, options: PaperOptions = PaperOptions()): PaperTexture =
        paperLayers(kind, dark, options).mapNotNull { it.texture }.single()

    @Test fun theThreeComeOnTheWheelAfterTheOldOnesAndAreReadBack() {
        assertEquals(listOf("None", "Dusk", "Onionskin", "Felt", "Laid", "Grain", "Papyrus", "Fiber", "Pique"), PAPER_LABELS.values.toList())
        for (id in listOf("papyrus", "fiber", "pique")) assertEquals(id, parsePaper(id, "none"))
        // The five dropped image papers read as the nearest paper left.
        assertEquals(listOf("press", "press", "onion", "none", "none"), listOf("rag", "wool", "tissue", "crumple", "brushed").map { parsePaper(it, "dusk") })
    }

    @Test fun aTileTakesItsDepthByDayByNightAndOnBlack() {
        val day = texture("papyrus", false)
        assertEquals("papyrus", day.file)
        assertEquals(9.0, day.depth, 1e-9)
        assertFalse(day.black)
        assertEquals(15.0, texture("fiber", true).depth, 1e-9)
        val black = texture("fiber", true, PaperOptions(nearBlack = true))
        assertTrue(black.black)
        assertEquals(26.0, black.depth, 1e-9)
        // A pure black page is black too; a light page never is.
        assertTrue(texture("fiber", true, PaperOptions(black = true)).black)
        assertFalse(texture("fiber", false, PaperOptions(nearBlack = true)).black)
        assertEquals(listOf(5.0, 6.0, 12.0), listOf(texture("pique", false), texture("pique", true), texture("pique", true, PaperOptions(nearBlack = true))).map { it.depth })
    }

    @Test fun sizeAndEdgesWorkAsOnTheOtherPapers() {
        assertEquals("192px 192px", paperLayers("pique", false, PaperOptions(scale = 0.5)).first { it.texture != null }.size)
        assertEquals("768px 768px", paperLayers("pique", false, PaperOptions(scale = 2.0)).first { it.texture != null }.size)
        // The size slider's whole range, 50 to 200: twice its size at the top, a larger scale held there.
        assertEquals("768px 768px", paperLayers("pique", false, PaperOptions(scale = 8.0)).first { it.texture != null }.size)
        assertEquals("400px 400px", paperLayers("press", false, PaperOptions(scale = 8.0)).first { it.tile != null }.size)
        // Edges is the vignette, as for every paper.
        assertEquals(paperLayers("pique", false).size + 1, paperLayers("pique", false, PaperOptions(vignette = 0.5)).size)
    }

    @Test fun eachTileComesWithWhatTheSpecGivesIt() {
        // Fiber alone; Papyrus and Pique with the page's light.
        assertEquals(1, paperLayers("fiber", false).size)
        assertTrue(paperLayers("papyrus", false).size > 1)
        assertTrue(paperLayers("pique", false).size > 1)
    }

    @Test fun aPageAllButBlack() {
        assertTrue(isNearBlack("#000000"))
        assertTrue(isNearBlack("#0b0a00"))
        assertFalse(isNearBlack("#0c0000"))
        assertFalse(isNearBlack("#121212"))
        assertFalse(isNearBlack("not a color"))
    }
}
