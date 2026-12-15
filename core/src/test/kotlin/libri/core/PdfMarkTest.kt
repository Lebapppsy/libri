package libri.core

import libri.core.reader.PdfMark
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** A PDF highlight's place: the page as a page's CFI, the words' boxes after it. */
class PdfMarkTest {
    @Test fun keepsAPagesHighlightBoxesInItsPlace() {
        val boxes = floatArrayOf(0.1f, 0.2f, 0.5f, 0.25f, 0.1f, 0.26f, 0.333333f, 0.31f)
        val place = PdfMark.place(4, boxes)
        assertEquals("epubcfi(/6/10)!pdf:0.1,0.2,0.5,0.25;0.1,0.26,0.3333,0.31", place)
        assertEquals(4, PdfMark.pageOf(place))
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.5f, 0.25f, 0.1f, 0.26f, 0.3333f, 0.31f), PdfMark.boxesOf(place), 0.0001f)
        // The page's own CFI keeps reading it: a bookmark's and a highlight's places name the same page.
        assertEquals(4, libri.engine.place.Cfi.pageOf(place))
    }

    @Test fun readsNothingFromOtherPlacesOrBrokenBoxes() {
        assertEquals(-1, PdfMark.pageOf("epubcfi(/6/10)"))
        assertEquals(-1, PdfMark.pageOf("epubcfi(/6/4!/4/2,/1:0,/1:5)"))
        assertEquals(0, PdfMark.boxesOf("epubcfi(/6/10)").size)
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 1f), PdfMark.boxesOf("epubcfi(/6/2)!pdf:x,1,2;0,0,1,1;5,5,5,5"), 0f)
    }
}
