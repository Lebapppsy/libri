package libri.app

import libri.app.screens.reader.PdfSearch
import libri.engine.place.Cfi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * A PDF's search finds made into a book's (screens/reader/PdfSearch): the words round a find, cut at a space with dots
 * and their white space as one space; where a find starts when the renderer's place is off; its place, which names its
 * page; and its boxes as fractions of the page.
 */
class PdfSearchTest {
    private fun excerpt(text: String, start: Int, end: Int) = PdfSearch.excerptOf(text, start, end)

    /** White space and control characters as one space, none at the ends. */
    private fun collapsed(s: String): String = s.replace(Regex("[\\s\\x00-\\x1F]+"), " ").trim()

    @Test fun aShortPageIsShownWholeWithTheFindMarked() {
        val text = "The lamp was lit at dusk."
        assertEquals(Triple(text, 4, 8), excerpt(text, 4, 8))
        assertEquals(Triple(text, 0, 3), excerpt(text, 0, 3))
        assertEquals(Triple(text, 20, 25), excerpt(text, 20, 25))
    }

    @Test fun whiteSpaceLineEndsAndControlCharactersBecomeOneSpace() {
        val text = "  First line\n\nsecond\tline   ends\u0002here \n"
        val at = text.indexOf("ends")
        val (words, a, b) = excerpt(text, at, at + 4)
        assertEquals("First line second line ends here", words)
        assertEquals("ends", words.substring(a, b))
    }

    @Test fun aLongPageIsCutAtASpaceOnEachSideWithDots() {
        // Words of nine letters and a space: the cut 50 before the find falls on a word, moved on to the space after it.
        val text = "abcdefghi ".repeat(6) + "lantern" + " jklmnopqr".repeat(6)
        val (words, a, b) = excerpt(text, 60, 67)
        assertEquals("…" + "abcdefghi ".repeat(4) + "lantern" + " jklmnopqr".repeat(4) + "…", words)
        assertEquals("lantern", words.substring(a, b))
    }

    @Test fun withNoSpaceNearTheCutTheWordIsCut() {
        val text = "z".repeat(80) + " lantern " + "q".repeat(80)
        val (words, a, b) = excerpt(text, 81, 88)
        assertEquals("…" + "z".repeat(49) + " lantern " + "q".repeat(49) + "…", words)
        assertEquals("lantern", words.substring(a, b))
    }

    @Test fun placesOutsideTheTextAreHeldToIt() {
        assertEquals(Triple("short words", 0, 11), excerpt("short words", -3, 99))
        assertEquals(Triple("short words", 8, 8), excerpt("short words", 8, 2))
        assertEquals(Triple("", 0, 0), excerpt("", 0, 4))
    }

    @Test fun anExcerptHoldsItsFindWholeAndLosesNothingButAtItsDots() {
        val random = Random(7)
        val gaps = listOf(" ", " ", " ", "  ", "\n", "\n\n", "\t", "\u0002", " \r\n")
        repeat(2000) { run ->
            val parts = ArrayList<String>()
            repeat(random.nextInt(1, 40)) {
                parts += (1..random.nextInt(1, 14)).map { 'a' + random.nextInt(26) }.joinToString("")
                parts += gaps[random.nextInt(gaps.size)]
            }
            val text = parts.joinToString("")
            val wordAt = random.nextInt(parts.size / 2) * 2
            val start = parts.take(wordAt).sumOf { it.length }
            val find = parts[wordAt]
            val (words, a, b) = excerpt(text, start, start + find.length)
            val case = "run $run: [$text] at $start"
            assertEquals(case, find, words.substring(a, b))
            val leading = words.startsWith("…")
            val trailing = words.endsWith("…") && words.length > 1
            val body = words.removePrefix("…").removeSuffix("…")
            assertFalse(case, body.contains("  ") || body.startsWith(" ") || body.endsWith(" "))
            assertTrue(case, body.length <= find.length + 2 * 50)
            val whole = collapsed(text)
            assertTrue(case, whole.contains(body))
            if (!leading) assertTrue("$case: lost its start", whole.startsWith(body))
            if (!trailing) assertTrue("$case: lost its end", whole.endsWith(body))
        }
    }

    @Test fun aFindStartsWhereTheRendererSaysWhenItsWordsAreThere() {
        val text = "A lamp, a Lamp, a lamp."
        assertEquals(2, PdfSearch.startOf(text, "lamp", 2, 0))
        // Case aside, as the renderer's search.
        assertEquals(10, PdfSearch.startOf(text, "lamp", 10, 6))
    }

    @Test fun aFindTheRendererPlacesWrongIsTheNextSuchWordsAfterTheFindBefore() {
        val text = "A lamp, a Lamp, a lamp."
        // The renderer's places off by one, as when its text and the page's are counted apart.
        assertEquals(2, PdfSearch.startOf(text, "lamp", 3, 0))
        assertEquals(10, PdfSearch.startOf(text, "lamp", 11, 6))
        assertEquals(18, PdfSearch.startOf(text, "lamp", 19, 14))
        assertEquals(10, PdfSearch.startOf(text, "lamp", -1, 6))
    }

    @Test fun aFindWhoseWordsAreNotInThePagesTextKeepsTheRenderersPlaceHeldToTheText() {
        assertEquals(3, PdfSearch.startOf("a lantern", "lamp", 3, 0))
        assertEquals(9, PdfSearch.startOf("a lantern", "lamp", 40, 0))
        assertEquals(0, PdfSearch.startOf("a lantern", "lamp", -1, 0))
    }

    @Test fun aFindsPlaceNamesItsPageAndWhereItStarts() {
        assertEquals("epubcfi(/6/2!/0:17)", PdfSearch.placeOf(0, 17))
        assertEquals("epubcfi(/6/20!/0:0)", PdfSearch.placeOf(9, -1))
        for (page in listOf(0, 1, 9, 10, 99, 1234)) assertEquals(page, Cfi.pageOf(PdfSearch.placeOf(page, 5)))
        // Two finds on a page have two places, so each keeps its own boxes.
        assertNotEquals(PdfSearch.placeOf(3, 10), PdfSearch.placeOf(3, 40))
    }

    @Test fun aFindsBoxesAreFractionsOfItsPageHeldToIt() {
        val size = floatArrayOf(200f, 100f)
        assertArrayEquals(floatArrayOf(0.05f, 0.2f, 0.55f, 0.7f), PdfSearch.fractions(floatArrayOf(10f, 20f, 110f, 70f), size), 1e-6f)
        assertArrayEquals(floatArrayOf(0f, 1f, 1f, 0.8f), PdfSearch.fractions(floatArrayOf(-5f, 120f, 250f, 80f), size), 1e-6f)
        assertEquals(0, PdfSearch.fractions(floatArrayOf(10f, 20f, 30f, 40f), floatArrayOf(0f, 100f)).size)
        assertEquals(0, PdfSearch.fractions(floatArrayOf(10f, 20f, 30f, 40f), floatArrayOf(200f, 0f)).size)
    }
}
