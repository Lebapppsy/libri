package libri.engine

import libri.engine.render.DisplayList
import libri.engine.render.PageLines
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lines the lab inks read of a page. */
class PageLinesTest {
    private fun line(list: DisplayList, base: Float, size: Float, glyphs: Int) {
        list.run(1, size, 0)
        for (i in 0 until glyphs) list.glyph(i, i * 8f, base)
    }

    @Test fun aDropCapDoesNotGiveItsLineItsSize() {
        // Three lines 24 px apart at 16 px, a three-line cap of 85 px standing on the third line's baseline: the third line
        // keeps its own size, not the cap's, so its x-height stays below the line before and it does not join the second.
        val list = DisplayList()
        line(list, 40f, 16f, 30)
        line(list, 64f, 16f, 30)
        line(list, 88f, 16f, 30)
        list.run(2, 85f, 0)
        list.glyph(99, 0f, 88f)
        val lines = PageLines.of(list, 0f, 1f)!!
        assertEquals(listOf(32f, 40f, 56f, 64f, 80f, 88f), lines.toList())
        // A superscript still joins its line.
        val sup = DisplayList()
        line(sup, 40f, 16f, 30)
        line(sup, 34f, 10f, 2)
        assertEquals(listOf(32f, 40f), PageLines.of(sup, 0f, 1f)!!.toList())
    }

    @Test fun aDropCapIsBoxedForTheInkToLeaveItsToneAlone() {
        // The strip is one column for the page: unboxed, the cap crosses three lines' rows and its tone swings three times
        // down the letter. The cap (a glyph over 1.5 times its line's size) is boxed; headings and plain lines are not.
        val list = DisplayList()
        line(list, 40f, 16f, 30)
        line(list, 64f, 16f, 30)
        line(list, 88f, 16f, 30)
        list.run(2, 80f, 0)
        list.glyph(99, 4f, 88f)
        list.run(3, 32f, 0)
        list.glyph(5, 0f, 140f)
        list.glyph(6, 20f, 140f)
        val cap = PageLines.cap(list, 10f, 0f, 1f)!!
        // From the glyph's left to a size to its right, from 0.8 of a size above its baseline to the baseline.
        assertEquals(listOf(14f, 24f, 94f, 88f), cap.toList())
        val plain = DisplayList()
        line(plain, 40f, 16f, 30)
        line(plain, 80f, 32f, 5)
        assertEquals(null, PageLines.cap(plain, 0f, 0f, 1f))
    }
}
