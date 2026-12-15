package libri.core

import libri.core.dict.ENGLISH
import libri.core.dict.Html
import libri.core.dict.parseWiktionaryPage
import org.junit.Assert.assertEquals
import org.junit.Test

/** Not ported: the HTML reader that stands in for the browser's DOMParser (dict/Html.kt). */
class HtmlTest {
    @Test fun readsPagesAsABrowserWouldMendThem() {
        // Character references decoded, and written back as innerHTML writes them.
        val text = Html.parse("<p class=\"a  b\" title='x&quot;y'>a&nbsp;b &amp; &lt;c&gt; &#x219;&#539; &bogus; &amp</p>")
        val p = text.children[0]
        assertEquals("a b & <c> șț &bogus; &", p.textContent)
        assertEquals("<p class=\"a  b\" title=\"x&quot;y\">a&nbsp;b &amp; &lt;c&gt; șț &amp;bogus; &amp;</p>", text.innerHTML)
        assertEquals(true, p.hasClass("b"))
        // End tags left out, stray ones passed over, void elements and raw text.
        val list = Html.parse("<ol><li>one<li>two</div><dl><dt>a<dd>b<dd>c</dl></ol><p>x<p>y<br>z</span></p><style>a<b>{}</style><!-- c -->")
        val ol = list.children[0]
        assertEquals(listOf("one", "twoabc"), ol.children.map { it.textContent })
        assertEquals(listOf("dt", "dd", "dd"), ol.children[1].children[0].children.map { it.tag })
        assertEquals(listOf("ol", "p", "p", "style"), list.children.map { it.tag })
        assertEquals("y<br>z", list.children[2].innerHTML)
        assertEquals("a<b>{}", list.children[3].textContent)
        // A whole page, its language found by its heading's words when it has no id.
        val page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"/><title>dog &amp; co</title><style>h2{}</style></head>" +
            "<body><section><h2>English</h2><section><h3>Noun</h3><ol><li>An animal.</li></ol></section></section></body></html>"
        assertEquals(listOf("An animal."), parseWiktionaryPage(page, ENGLISH)?.parts?.get(0)?.senses?.map { it.definition })
        // Absurdly deep markup is read without running out of stack, its text kept.
        val deep = Html.parse("${"<b>".repeat(100_000)}deep${"</b>".repeat(100_000)}")
        assertEquals("deep", deep.textContent)
        assertEquals("deep", Html.parse(deep.innerHTML).textContent)
    }
}
