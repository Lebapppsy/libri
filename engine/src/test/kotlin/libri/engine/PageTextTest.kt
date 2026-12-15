package libri.engine

import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.render.DisplayList
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pages kept as text ([PageText]): a change in how they are laid out shows in `engine/src/test/pages` as a diff. */
class PageTextTest {
    private val sheet = "p{margin:0;text-indent:1em;line-height:20px} h1{font-size:24px;margin:0 0 10px} hr{margin:10px 0;border-top:1px solid} " +
        ".c{text-align:center;text-indent:0} img{width:40px;height:30px}"

    /** Every page of the first chapter of an EPUB made of `bodies`, as text, a line between pages. */
    private fun pages(bodies: List<String>, width: Float = 160f, height: Float = 200f, css: String = sheet): String {
        val text = FakeText()
        val png = OtherBooks.png(40, 30)
        val session = Books.session(Books.epub(bodies, css, mapOf("OEBPS/images/a.png" to png), "<item id=\"a\" href=\"images/a.png\" media-type=\"image/png\"/>"), text)
        val l = ChapterLayout()
        session.layout(0, LayoutSpec(width, height, 16f, "serif"), l)
        val list = DisplayList()
        return (0 until l.pageCount).joinToString("----\n") { p ->
            session.page(l, p, 0f, 0f, list)
            PageText.of(list, text::faceName)
        }
    }

    @Test fun aPageReadsAsText() {
        val shown = pages(listOf("<p>ab <i>cd</i> ef</p>"), width = 300f)
        assertEquals("14.8: [serif|400|false 16] 16:\"ab\" [serif|400|true 16] 36:\"cd\" [serif|400|false 16] 56:\"ef\"\n", shown)
    }

    @Test fun aChapterOfEveryKind() {
        PageText.expect("every-kind", pages(listOf(
            "<h1>One</h1><p>The first words of the text, set to wrap at the edge.</p><p>A second one, with x<sup>2</sup> " +
                "and <u>under</u> and <s>gone</s>.</p><hr/><p class=\"c\">Centered</p>" +
                "<p class=\"c\"><img src=\"../images/a.png\" alt=\"A\"/></p><ul><li>first</li><li>second</li></ul>" +
                "<p>A last paragraph long enough to run onto the next page of the two, or so it is hoped here.</p>",
        )))
    }
}
