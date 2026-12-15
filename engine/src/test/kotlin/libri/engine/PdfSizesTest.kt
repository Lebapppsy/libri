package libri.engine

import libri.engine.io.ArraySource
import libri.engine.pages.PdfScans
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Every page's size read from the file's page tree in one walk, as the phone's PDF code shows it: the crop box within the
 * media box, turned by the rotation, scaled by the user unit. PDFs built here.
 */
class PdfSizesTest {
    @Test fun eachPageIsItsBoxTurnedAndScaled() {
        val file = pdf(
            "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R 6 0 R 7 0 R] /Count 6 /MediaBox [0 0 600 800] >>",
            // Inherits the media box.
            "<< /Type /Page /Parent 2 0 R >>",
            // A crop box inside its own media box.
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /CropBox [36 36 576 756] >>",
            // Turned a quarter: width and height change places.
            "<< /Type /Page /Parent 2 0 R /Rotate 90 >>",
            // A node of two pages, turned three quarters for both, the second its own way back to upright.
            "<< /Type /Pages /Parent 2 0 R /Kids [8 0 R 9 0 R] /Count 2 /Rotate 270 >>",
            // A user unit of 2: twice as large.
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /UserUnit 2 >>",
            "<< /Type /Page /Parent 6 0 R >>",
            "<< /Type /Page /Parent 6 0 R /Rotate -360 >>",
        )
        // In the tree's order: the node's two pages come before the page after it (the user unit's, last).
        assertArrayEquals(floatArrayOf(600f, 800f, 540f, 720f, 800f, 600f, 800f, 600f, 600f, 800f, 600f, 800f), PdfScans(ArraySource(file)).pageSizes(6), 0.01f)
    }

    @Test fun aCropBoxLargerThanTheMediaIsCutToIt() {
        val file = pdf(
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 500 700] /CropBox [-50 -50 550 750] >>",
        )
        assertArrayEquals(floatArrayOf(500f, 700f), PdfScans(ArraySource(file)).pageSizes(1), 0.01f)
    }

    /** A page whose box cannot be read (no media box anywhere): no sizes at all, so the renderer gives every one. */
    @Test fun aPageWithNoBoxGivesNoSizes() {
        val file = pdf(
            "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] >>",
            "<< /Type /Page /Parent 2 0 R >>",
        )
        assertEquals(null, PdfScans(ArraySource(file)).pageSizes(2))
    }

    @Test fun aFileThatDoesNotHoldThePagesGivesNoSizes() {
        val file = pdf(
            "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 600 800] >>",
            "<< /Type /Page /Parent 2 0 R >>",
        )
        // The phone's PDF code counted more pages than the tree holds: the renderer's way is kept.
        assertEquals(null, PdfScans(ArraySource(file)).pageSizes(3))
        assertEquals(null, PdfScans(ArraySource(ByteArray(300))).pageSizes(1))
        // A tree that goes round on itself ends, with no sizes.
        val round = pdf(
            "<< /Type /Pages /Kids [3 0 R] /Count 2 /MediaBox [0 0 600 800] >>",
            "<< /Type /Pages /Parent 2 0 R /Kids [2 0 R] /Count 2 >>",
        )
        assertEquals(null, PdfScans(ArraySource(round)).pageSizes(2))
    }

    /** A PDF of the given objects, numbered from 2 (1 is the catalog, its page tree 2). */
    private fun pdf(vararg objects: String): ByteArray {
        val out = ByteArrayOutputStream()
        val offs = ArrayList<Int>()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        w("%PDF-1.4\n")
        offs += out.size(); w("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
        objects.forEachIndexed { i, o -> offs += out.size(); w("${i + 2} 0 obj $o endobj\n") }
        val xref = out.size()
        w("xref\n0 ${offs.size + 1}\n0000000000 65535 f \n")
        for (o in offs) w(String.format("%010d 00000 n \n", o))
        w("trailer << /Size ${offs.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }
}
