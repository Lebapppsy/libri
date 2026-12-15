package libri.core

import libri.core.audio.chapterTitleFromFileName
import libri.core.audio.isFileNameLeftover
import libri.engine.util.NaturalOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test/natural-sort.test.ts: chapterTitleFromFileName, and the two naturalCompare cases the engine's OrderAndIndexTest
 * does not carry (the others are there, with NaturalOrder).
 */
class NaturalSortTest {
    private fun sign(n: Int) = Integer.signum(n)

    // describe('naturalCompare')

    @Test fun isAConsistentOrderTransitiveOverAShuffledList() {
        val list = listOf(
            "10 - End.mp3",
            "2 - Middle.mp3",
            "02 - Middle.mp3",
            "1 - Start.mp3",
            "bonus.mp3",
            "Bonus.mp3",
            "001 - Start.mp3",
            "Chapter 9",
            "chapter 09",
            "Chapter 9a",
        )
        val sorted = list.sortedWith(NaturalOrder)
        for (i in sorted.indices) {
            for (j in i + 1 until sorted.size) assertTrue("${sorted[i]} < ${sorted[j]}", NaturalOrder.compare(sorted[i], sorted[j]) < 0)
        }
        assertEquals(sorted, list.reversed().sortedWith(NaturalOrder))
    }

    @Test fun comparesAstralCharactersByCodePoint() {
        assertEquals(-1, sign(NaturalOrder.compare("x\uffff", "x\ud83c\udfa7")))
    }

    // describe('chapterTitleFromFileName')

    @Test fun chapterTitleFromFileNameGivesTheTitle() { // it.each('%s gives %s')
        val cases = listOf(
            "01 - The Beginning.mp3" to "The Beginning",
            "Chapter_03.mp3" to "Chapter 03",
            "03.mp3" to "Track 3",
            "000.mp3" to "Track 0",
            "01_The_Long_Road.mp3" to "The Long Road",
            "7. Seven.mp3" to "Seven",
            "12) Twelve.m4a" to "Twelve",
            "05 \u2013 En Dash.mp3" to "En Dash",
            "09 Space Only.mp3" to "Space Only",
            "Prologue.MP3" to "Prologue",
            "  Too   many    spaces .mp3" to "Too many spaces",
            "Book/Disc 1/04 - Inside a Folder.mp3" to "Inside a Folder",
            "C:\\Books\\02 - Windows Path.mp3" to "Windows Path",
            "1.5 Interlude.mp3" to "1.5 Interlude",
            "Part 1.5.mp3" to "Part 1.5",
            "No extension" to "No extension",
            "2001 - A Space Odyssey.flac" to "A Space Odyssey",
        )
        for ((name, title) in cases) assertEquals(name, title, chapterTitleFromFileName(name))
    }

    @Test fun aMachineMadeFileNameLeavesNoTitleWorthShowing() {
        assertTrue(isFileNameLeftover("countofmontecristo 001 dumas 64kb", "countofmontecristo_001_dumas_64kb.mp3"))
        assertTrue(isFileNameLeftover("Chapter 03", "Chapter_03.mp3"))
        assertTrue(isFileNameLeftover("Track 3", "03.mp3"))
        // Words for reading, a name with spaces, or a title from the file's tags: kept.
        assertFalse(isFileNameLeftover("The Long Road", "01_The_Long_Road.mp3"))
        assertFalse(isFileNameLeftover("The Beginning", "01 - The Beginning.mp3"))
        assertFalse(isFileNameLeftover("Part 1.5", "Part 1.5.mp3"))
        assertFalse(isFileNameLeftover("Marseilles: The Arrival", "countofmontecristo_001_dumas_64kb.mp3"))
    }
}
