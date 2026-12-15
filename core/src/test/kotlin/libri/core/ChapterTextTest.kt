package libri.core

import libri.core.sync.ChapterText
import libri.core.sync.SyncText
import libri.engine.xml.Dom
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import libri.engine.xml.XmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chapter walk against the reference's Strip (docs/sync/reference/real.py) on one made chapter with
 * notes, nested blocks and a line break. What Strip and sentences_of give for this chapter was taken by running them
 * on it, and stands below.
 */
class ChapterTextTest {
    private val chapter = """
        <?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
        <head><title>A made chapter</title><style>p { margin: 0 }</style></head>
        <body>
        <section epub:type="chapter">
        <h1>The First Morning</h1>
        <div class="outer"><div class="inner"><p>The gate stood open.<a epub:type="noteref" href="#n1">1</a> Nobody had closed it since the rain; the hinges were red.</p>
        <blockquote><p>Come in, said the sign,<br/>and wipe your feet.</p></blockquote></div>
        <p>She went in. <span>Was anyone <em>there</em>?</span> No one answered!</p></div>
        <ul><li>One lamp.</li><li>Two chairs, <b>both</b> broken.</li></ul>
        <aside epub:type="footnote" id="n1"><p>1. The gate was <span>taken</span> down later.</p><aside><p>A note inside the note.</p></aside></aside>
        <p>After the note the story goes on.<sup><a role="doc-noteref" href="#n2">2</a></sup></p>
        <div role="doc-endnotes"><div><p>2. It did not go on for long.</p></div></div>
        <p>The end of it.</p>
        </section>
        </body>
        </html>
    """.trimIndent() + "\n"

    /** Strip's text for the chapter, cut at its line breaks, each line's spaces made one, the empty lines left out. */
    private val stripLines = listOf(
        "The First Morning",
        "The gate stood open. Nobody had closed it since the rain; the hinges were red.",
        "Come in, said the sign,",
        "and wipe your feet.",
        "She went in. Was anyone there? No one answered!",
        "One lamp.",
        "Two chairs, both broken.",
        "After the note the story goes on.",
        "The end of it.",
    )

    /** sentences_of for the chapter. */
    private val stripSentences = listOf(
        "The First Morning",
        "The gate stood open.",
        "Nobody had closed it since the rain;",
        "the hinges were red.",
        "Come in, said the sign,",
        "and wipe your feet.",
        "She went in.",
        "Was anyone there?",
        "No one answered!",
        "One lamp.",
        "Two chairs, both broken.",
        "After the note the story goes on.",
        "The end of it.",
    )

    /** What the chapter keeps in notes and their marks, which neither reads. */
    private val notes = listOf("1", "1. The gate was ", "taken", " down later.", "A note inside the note.", "2", "2. It did not go on for long.")

    private class Walked(val dom: Dom, val text: String, val nodes: IntArray, val offsets: IntArray, val notes: Int)

    private fun walked(dom: Dom): Walked {
        val text = StringBuilder()
        val nodes = IntArray(dom.charCount + dom.size * 2 + 16)
        val offsets = IntArray(nodes.size)
        val notes = ChapterText.walk(dom, text, nodes, offsets)
        return Walked(dom, text.toString(), nodes, offsets, notes)
    }

    private fun asXml(): Walked {
        val xml = XmlParser(Name.interner())
        val dom = xml.parse(chapter.toCharArray(), chapter.length)
        assertTrue("the made chapter is well-formed", xml.wellFormed)
        return walked(dom)
    }

    private fun asHtml(): Walked = walked(HtmlParser(Name.interner()).parse(chapter.toCharArray(), chapter.length))

    private fun lines(text: String): List<String> = text.split('\n').map { it.split(' ', '\t', '\r').filter { w -> w.isNotEmpty() }.joinToString(" ") }.filter { it.isNotEmpty() }

    @Test fun theWalksLinesAreStrips() {
        assertEquals(stripLines, lines(asXml().text))
        assertEquals("read as tag soup", stripLines, lines(asHtml().text))
    }

    @Test fun itsSentencesAreTheReferences() {
        assertEquals(stripSentences, SyncText.sentences(asXml().text).map { it.text })
        assertEquals("read as tag soup", stripSentences, SyncText.sentences(asHtml().text).map { it.text })
    }

    @Test fun theNotesAreCountedAndLeftOut() {
        for (w in listOf(asXml(), asHtml())) {
            assertEquals(notes.sumOf { it.length }, w.notes)
            for (note in notes.filter { it.length > 1 }) assertTrue(note, note !in w.text)
        }
    }

    /** Each character is told with the node and the offset it came from: a text's own character, or a block's line break. */
    @Test fun everyCharacterKnowsItsNode() {
        for (w in listOf(asXml(), asHtml())) {
            assertTrue(w.text.length <= w.nodes.size)
            for (i in w.text.indices) {
                val node = w.nodes[i]
                if (w.dom.isText(node)) assertEquals("character $i", w.text[i], w.dom.chars[w.dom.a0[node] + w.offsets[i]])
                else {
                    assertEquals("character $i", '\n', w.text[i])
                    assertEquals(0, w.offsets[i])
                }
            }
        }
    }

    /** A sentence begins in the text node that holds its first letter, also after a note's mark and inside nested blocks. */
    @Test fun aSentenceBeginsWhereItsFirstLetterIs() {
        val w = asXml()
        for (piece in SyncText.sentences(w.text)) {
            val node = w.nodes[piece.start]
            assertTrue(piece.text, w.dom.isText(node))
            assertEquals(piece.text, piece.text[0], w.dom.chars[w.dom.a0[node] + w.offsets[piece.start]])
        }
    }
}
