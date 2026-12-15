package libri.engine

import libri.engine.io.ArraySource
import libri.engine.pages.PdfLinks
import libri.engine.pages.PdfPageLink
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * A PDF page's links, read from the file: where each lies on the page as it is shown (its crop box, turned by its
 * rotation), and where it goes, by every way a link names its page or a web address. PDFs built here.
 */
class PdfLinksTest {
    /** Three pages: 3 is page 0 (600 by 800); 5 and 6, under 4 (which turns them a quarter and crops them), pages 1 and 2. */
    private val pages = mapOf(
        2 to "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 3 /MediaBox [0 0 600 800] >>",
        3 to "<< /Type /Page /Parent 2 0 R /Annots [20 0 R 21 0 R 22 0 R 23 0 R 24 0 R 25 0 R] >>",
        4 to "<< /Type /Pages /Parent 2 0 R /Kids [5 0 R 6 0 R] /Count 2 /Rotate 90 /CropBox [50 50 550 750] >>",
        5 to "<< /Type /Page /Parent 4 0 R /Annots 30 0 R >>",
        6 to "<< /Type /Page /Parent 4 0 R /Rotate 180 /Annots [31 0 R] >>",
    )

    private val catalog = "<< /Type /Catalog /Pages 2 0 R /Names << /Dests 40 0 R >> /Dests 41 0 R >>"

    private val annots = mapOf(
        // Straight to a page; through a GoTo to a name in the tree; a name in the older dictionary; out to the web.
        20 to "<< /Type /Annot /Subtype /Link /Rect [100 700 200 720] /Dest [5 0 R /XYZ 0 800 null] >>",
        21 to "<< /Type /Annot /Subtype /Link /Rect [200 600 100 580] /A << /S /GoTo /D (intro) >> >>",
        22 to "<< /Type /Annot /Subtype /Link /Rect [10 10 20 20] /Dest /old >>",
        23 to "<< /Type /Annot /Subtype /Link /Rect [300 100 500 120] /A << /S /URI /URI (http://example.com/a) >> >>",
        // Not a link; a link to another file: neither is kept.
        24 to "<< /Type /Annot /Subtype /Widget /Rect [0 0 50 50] >>",
        25 to "<< /Type /Annot /Subtype /Link /Rect [0 0 50 50] /A << /S /GoToR /F (other.pdf) /D [0 /Fit] >> >>",
        30 to "[32 0 R]",
        31 to "<< /Subtype /Link /Rect [100 100 200 120] /Dest [3 0 R /Fit] >>",
        32 to "<< /Subtype /Link /Rect [100 100 200 120] /Dest [6 0 R /Fit] >>",
        40 to "<< /Names [(intro) << /D [6 0 R /Fit] >>] >>",
        41 to "<< /old [3 0 R /Fit] >>",
    )

    private fun links(bytes: ByteArray, page: Int): List<Triple<List<Float>, Int, String?>> =
        PdfLinks(ArraySource(bytes)).on(page).map { l: PdfPageLink -> Triple(l.box.toList(), l.page, l.url) }

    @Test fun aPagesLinksAreReadWithWhereTheyGo() {
        val file = pdf(mapOf(1 to catalog) + pages + annots)
        assertEquals(listOf(
            Triple(listOf(100f, 80f, 200f, 100f), 1, null),
            Triple(listOf(100f, 200f, 200f, 220f), 2, null),
            Triple(listOf(10f, 780f, 20f, 790f), 0, null),
            Triple(listOf(300f, 680f, 500f, 700f), -1, "http://example.com/a"),
        ), links(file, 0))
    }

    // Turned a quarter, a page's top left is its crop box's bottom left; turned a half, its bottom right.
    @Test fun aTurnedAndCroppedPagesBoxesAreAsItIsShown() {
        val file = pdf(mapOf(1 to catalog) + pages + annots)
        assertEquals(listOf(Triple(listOf(50f, 50f, 70f, 150f), 2, null)), links(file, 1))
        assertEquals(listOf(Triple(listOf(350f, 50f, 450f, 70f), 0, null)), links(file, 2))
    }

    @Test fun aPageWithoutLinksABrokenFileAndALockedOneGiveNothing() {
        val file = pdf(mapOf(1 to catalog) + pages + annots)
        assertEquals(emptyList<Any>(), links(file, 7))
        assertEquals(emptyList<Any>(), links(ByteArray(300) { 'x'.code.toByte() }, 0))
        assertEquals(emptyList<Any>(), links(pdf(mapOf(1 to catalog) + pages + annots, "/Encrypt << /Filter /Standard /V 1 /R 2 >>"), 0))
        val broken = annots + mapOf(20 to "<< /Subtype /Link /Rect [1 2] /Dest [5 0 R /Fit] >>", 23 to "<< /Subtype /Link /Dest [99 0 R /Fit] /Rect [0 0 10 10] >>")
        assertEquals(listOf(100f, 200f, 200f, 220f), links(pdf(mapOf(1 to catalog) + pages + broken), 0).first().first)
    }

    /** A PDF of `objects` (number to body) with a classic cross-reference table. */
    private fun pdf(objects: Map<Int, String>, trailer: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        val offsets = HashMap<Int, Int>()
        w("%PDF-1.5\n")
        for ((n, body) in objects.toSortedMap()) {
            offsets[n] = out.size()
            w("$n 0 obj $body endobj\n")
        }
        val last = objects.keys.maxOrNull() ?: 0
        val xref = out.size()
        w("xref\n0 ${last + 1}\n0000000000 65535 f \n")
        for (n in 1..last) w(if (n in offsets) String.format("%010d 00000 n \n", offsets[n]) else "0000000000 00000 f \n")
        w("trailer << /Size ${last + 1} /Root 1 0 R $trailer >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }
}
