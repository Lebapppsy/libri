package libri.core

import libri.core.library.MADE_DESIGNS
import libri.core.library.MadeDesign
import libri.core.library.MadeShape
import libri.core.library.MadeCover
import libri.core.library.madeCover
import libri.core.library.wrapTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** test/made-cover.test.ts */
class MadeCoverTest {
    /** How far above a cover's foot the author's baseline stands at least: the progress badge's height and a little. */
    private val BADGE_CLEAR = 12.5
    private val titles = listOf(
        "The Salt Road", "Tin Robot", "Night Ferry", "A Quiet Orchard", "Glass Harbour", "The Long Road", "Winter Atlas", "Paper Kingdoms", "Ash and Honey",
        "The Lamplighter's Map", "Small Hours", "Copper Sea", "Field Notes on Rain", "Thirteen Bridges", "The Moth Garden", "Northbound", "Still Water", "Ordinary Giants", "Blue Hour",
        "Ash", "A very long title that goes on and on about rain and then some more of it", "Myths of Old", "Wuthering Heights", "To the Lighthouse",
    )

    @Test fun givesTheSameBookTheSameCoverEveryTime() {
        assertEquals(madeCover("The Salt Road", "Ana Morar"), madeCover("The Salt Road", "Ana Morar"))
    }

    @Test fun usesAllSixDesignsAcrossAShelf() {
        val seen = titles.map { madeCover(it, "Someone").design }.toSet()
        assertEquals(MADE_DESIGNS.sorted(), seen.sorted())
    }

    @Test fun keepsEveryWordAndShapeInsideTheCoverInABookShapeAndASquareOne() {
        for (ratio in listOf(1.5, 1.0, 1.3, 1.62)) {
            for (title in titles) {
                val c = madeCover(title, "Mara Lindqvist", ratio)
                assertEquals(60.0, c.width, 0.0)
                assertEquals(60 * ratio, c.height, 0.005)
                for (t in c.texts) {
                    assertTrue(t.x >= 0)
                    assertTrue(t.x <= 60)
                    assertTrue(t.y > 0)
                    assertTrue(t.y <= c.height)
                    assertTrue(t.size > 0)
                }
                // The title's lines fit the width at the size chosen (the big first letter is art, not a line to read).
                for (t in c.texts.filter { it.size <= 8.4 && it.size > 3.3 }) assertTrue("$title: ${t.text}", t.text.length * t.size * 0.56 <= 54)
            }
        }
    }

    /**
     * The shelf's progress badge sits in a cover's bottom left corner, about 10 units of the 60-unit width high: the author's
     * line stands clear of it on every design, a book's cover and a square audiobook's, and clear of the frame's ornament.
     */
    @Test fun theAuthorStandsClearOfTheProgressBadge() {
        val designs = HashSet<Any>()
        for (ratio in listOf(1.5, 1.0)) {
            for (title in titles.filter { it.length <= 24 }) {
                val c = madeCover(title, "Mary Shelley", ratio)
                designs += c.design
                val author = c.texts.single { it.text == "MARY SHELLEY" }
                assertTrue("${c.design} at $ratio: the author at ${author.y} of ${c.height}", author.y <= c.height - BADGE_CLEAR)
                for (s in c.shapes.filterIsInstance<MadeShape.Poly>()) {
                    if (c.design != MadeDesign.FRAME) continue
                    val bottom = s.points.maxOf { it.second }
                    assertTrue("the ornament above the author's letters", bottom < author.y - 2.6)
                }
            }
        }
        assertEquals("every design seen", 6, designs.size)
    }

    @Test fun wrapsALongTitleOnAtMostFiveLinesAndEndsItInThreeDots() {
        val lines = wrapTitle("A very long title that goes on and on about rain and then some more of it", 13)
        assertEquals(5, lines.size)
        assertTrue(lines[4].endsWith("…"))
        assertEquals(listOf("Ash"), wrapTitle("Ash", 9))
        assertEquals(listOf("The Salt", "Road"), wrapTitle("The Salt Road", 9))
    }

    @Test fun leavesNoAuthorLineWhenThereIsNoAuthorOrWhenTheCoverIsSmall() {
        fun upper(c: MadeCover) = c.texts.filter { it.size == 3.3 }
        assertEquals(0, upper(madeCover("Paper Kingdoms", "")).size)
        assertEquals(0, upper(madeCover("Paper Kingdoms", "Dan Sorescu", 1.5, true)).size)
        assertEquals("DAN SORESCU", upper(madeCover("Paper Kingdoms", "Dan Sorescu"))[0].text)
        assertTrue(upper(madeCover("Paper Kingdoms", "A Very Long Name Of An Author Indeed"))[0].text.endsWith("…"))
    }

    @Test fun standsAnEmptyTitleOnAQuestionMark() {
        assertTrue(madeCover("", "").texts.any { it.text == "?" })
    }
}
