package libri.core

import libri.core.sync.Known
import libri.core.sync.SyncFront
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import libri.engine.xml.XmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The front matter (SyncFront; search_check's THE FRONT MATTER), and how a book's files say what they are: their own
 * types, and the guide's and the landmarks' marks.
 */
class SyncFrontTest {
    private fun file(chars: Int, own: Set<String> = emptySet(), marks: Set<String> = emptySet()) = SyncFront.File(chars, own, marks)

    /**
     * Six files, a cover, a contents by the guide's mark, a short one, then chapters: the first three. A title page that
     * is a chapter: none. Two files that are both front matter: the first only, as the last never is.
     */
    @Test fun takesTheFilesBeforeTheBody() {
        val six = listOf(file(300, setOf("cover")), file(1200, marks = setOf("toc")), file(40), file(9000, setOf("chapter"), setOf("bodymatter")), file(8000), file(7000))
        assertEquals(1540.0, SyncFront.chars(six), 0.0)
        assertEquals(0.0, SyncFront.chars(listOf(file(5000, setOf("titlepage", "chapter")), file(6000), file(7000))), 0.0)
        assertEquals(100.0, SyncFront.chars(listOf(file(100, setOf("cover")), file(200, marks = setOf("titlepage")))), 0.0)
        assertEquals("no files", 0.0, SyncFront.chars(emptyList()), 0.0)
    }

    /**
     * Known with 1,540 characters of front matter in 40,000 and 2,100 s: with no place, the pace is the body's and the
     * guesses each way lay the body over the sound; with one place, the pace is still the body's; with two, as with none.
     */
    @Test fun knownLaysTheBodyOverTheSound() {
        val k = Known(40000.0, 2100.0, front = 1540.0)
        assertEquals(0.054602, k.pace(), 0.0000005)
        assertEquals(0.00, k.tOf(1000.0), 0.005)
        assertEquals(1007.96, k.tOf(20000.0), 0.005)
        assertEquals(1540.0, k.chOf(0.0), 0.05)
        assertEquals(19854.3, k.chOf(1000.0), 0.05)
        val one = Known(40000.0, 2100.0, listOf(Known.Place(20000.0, 1100.0)), front = 1540.0)
        assertEquals(0.054602, one.pace(), 0.0000005)
        assertEquals(553.98, one.tOf(10000.0), 0.005)
        assertEquals(9011.4, one.chOf(500.0), 0.05)
        val two = listOf(Known.Place(10000.0, 520.0), Known.Place(30000.0, 1600.0))
        val withFront = Known(40000.0, 2100.0, two, front = 1540.0)
        val without = Known(40000.0, 2100.0, two)
        for (c in listOf(0.0, 5000.0, 20000.0, 39000.0)) {
            assertEquals(without.tOf(c), withFront.tOf(c), 1e-9)
            assertEquals(without.chOf(c / 20), withFront.chOf(c / 20), 1e-9)
        }
    }

    /** A file's own types: those of its body and of the elements opening before its first text, as XML and as tag soup. */
    @Test fun readsAFilesOwnTypes() {
        fun types(html: String): Set<String> {
            val xml = XmlParser(Name.interner())
            val asXml = SyncFront.ownTypes(xml.parse(html.toCharArray(), html.length))
            assertTrue("well-formed", xml.wellFormed)
            assertEquals("as tag soup", asXml, SyncFront.ownTypes(HtmlParser(Name.interner()).parse(html.toCharArray(), html.length)))
            return asXml
        }
        fun page(body: String) = "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>t</title></head>$body</html>"
        assertEquals(setOf("frontmatter", "titlepage"), types(page("<body epub:type=\"frontmatter\">\n <section epub:type=\"TitlePage\"><h1>A</h1></section></body>")))
        assertEquals("a type after the first text is not the file's", setOf("chapter"),
            types(page("<body><section epub:type=\"chapter\"><h1>One</h1><p epub:type=\"dedication\">x</p></section></body>")))
        assertEquals("two words", setOf("bodymatter", "chapter"), types(page("<body><div epub:type=\"bodymatter chapter\"><p>x</p></div></body>")))
        assertEquals(emptySet<String>(), types(page("<body><p>x</p></body>")))
    }

    /**
     * The package's marks: the guide's references and the nav's landmarks, each path taken from where it is written (the
     * package's folder, the nav's) with its `..` steps and %-escapes undone, a fragment dropped. A book with no container
     * (not an EPUB) has none.
     */
    @Test fun readsTheGuideAndTheLandmarks() {
        val files = mapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>",
            "OEBPS/content.opf" to "<package><manifest><item id=\"nav\" href=\"nav/nav.xhtml\" properties=\"nav\" media-type=\"application/xhtml+xml\"/>" +
                "<item id=\"c0\" href=\"text/cover.xhtml\"/></manifest><spine><itemref idref=\"c0\"/></spine>" +
                "<guide><reference type=\"cover\" title=\"Cover\" href=\"text/cover.xhtml\"/><reference type=\"toc\" href=\"text/toc.xhtml#top\"/></guide></package>",
            "OEBPS/nav/nav.xhtml" to "<html><body><nav epub:type=\"toc\"><a href=\"../text/c%201.xhtml\">One</a></nav>" +
                "<nav epub:type=\"landmarks\"><ol><li><a epub:type=\"bodymatter\" href=\"../text/c%201.xhtml\">Start</a></li>" +
                "<li><a epub:type=\"cover\" href=\"../text/./cover.xhtml\">Cover</a></li></ol></nav></body></html>",
        ).mapValues { it.value.toByteArray() }
        assertEquals(
            mapOf("OEBPS/text/cover.xhtml" to setOf("cover"), "OEBPS/text/toc.xhtml" to setOf("toc"), "OEBPS/text/c 1.xhtml" to setOf("bodymatter")),
            SyncFront.marks { files[it] },
        )
        assertEquals("not an EPUB", emptyMap<String, Set<String>>(), SyncFront.marks { null })
    }
}
