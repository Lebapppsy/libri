package libri.engine

import libri.engine.io.ArraySource
import libri.engine.pages.PdfPageText
import libri.engine.pages.PdfScans
import libri.engine.pages.PicturePdf
import libri.engine.reflow.GrayPage
import libri.engine.reflow.PageText
import libri.engine.reflow.PhotoPages
import libri.engine.reflow.ScanPage
import libri.engine.reflow.ScanPages
import libri.engine.reflow.TextLine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Photos and screenshots made into PDFs, and what is read on them. The pictures are drawn here, as grays. */
class PicturePdfTest {
    @Test fun aPictureIsAPdfWhosePagesAreItsPicturesInPlace() {
        val parts = listOf(jpeg(1080, 2400), jpeg(1080, 700))
        val out = ByteArrayOutputStream()
        PicturePdf.write(listOf(PicturePdf.Leaf(parts[0], 1080, 2400), PicturePdf.Leaf(parts[1], 1080, 700)), out)
        val file = out.toByteArray()
        assertTrue(PicturePdf.isOne(ArraySource(file)))
        val scans = PdfScans(ArraySource(file))
        for ((i, jpeg) in parts.withIndex()) {
            val p = scans.picture(i)
            assertNotNull("page $i is its picture alone", p)
            assertArrayEquals(jpeg, file.copyOfRange(p!!.position.toInt(), (p.position + p.length).toInt()))
        }
        // One scale for both: as wide as each other, and the long side what a page is recognized at.
        assertArrayEquals(floatArrayOf(450f, 1000f, 450f, 291.67f), scans.pageSizes(2), 0.01f)
        val text = PdfPageText(ArraySource(file))
        assertEquals("no words of its own: it is recognized", 0, text.read(1)!!.chars)
        assertNull(text.read(2))
    }

    @Test fun anotherProgramsPdfIsNotTakenForAPicture() {
        assertFalse(PicturePdf.isOne(ArraySource("%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>".toByteArray())))
        assertFalse(PicturePdf.isOne(ArraySource("%PDF".toByteArray())))
    }

    @Test fun aPictureIsDecodedNoLargerThanReadingNeeds() {
        assertEquals("a phone's screen as it is", Pair(1080, 2400), PicturePdf.decodeSize(1080, 2400))
        assertEquals("a camera's fifty megapixels", Pair(2400, 3200), PicturePdf.decodeSize(6120, 8160))
        val (w, h) = PicturePdf.decodeSize(1440, 40_000)
        assertTrue("$w x $h", w.toLong() * h <= 20_000_000 && w > 700)
        assertEquals(Pair(1, 1), PicturePdf.decodeSize(1, 1))
    }

    @Test fun aLongScreenshotIsCutBetweenParagraphsNotThroughALine() {
        // Lines of 30 rows with 10 between them, and 40 more after each tenth.
        val rows = ArrayList<Int>()
        while (rows.size < 7000) { for (l in 0 until 10) { repeat(30) { rows.add(50) }; repeat(10) { rows.add(0) } }; repeat(40) { rows.add(0) } }
        val edges = rows.toIntArray()
        val ends = PicturePdf.cuts(edges, 2400)
        assertEquals(edges.size, ends.last())
        var from = 0
        for (e in ends) { assertTrue(e - from in 1..2400); from = e }
        for (e in ends.dropLast(1)) assertTrue("cut at $e", (e - 25..e + 24).all { edges[it] == 0 })
        // With nothing quiet to cut at, it is cut all the same.
        assertEquals(5000, PicturePdf.cuts(IntArray(5000) { 60 }, 2400).last())
        assertArrayEquals(intArrayOf(900), PicturePdf.cuts(IntArray(900), 2400))
    }

    @Test fun howFarAPhotoLeansIsToldFromItsLines() {
        for (lean in listOf(-4.0, -1.0, 2.6, 7.5)) assertEquals(lean, PhotoPages.lean(written(lean)).toDouble(), 0.25)
        assertEquals("level lines are left alone", 0f, PhotoPages.lean(written(0.0)), 0f)
        val sky = GrayPage(400, 300, ByteArray(400 * 300) { (200 - it / 400 / 3).toByte() })
        assertEquals("no lines, no lean", 0f, PhotoPages.lean(sky), 0f)
    }

    @Test fun theDeskRoundAPhotographedPageIsNoFigureAndTheDrawingOnItIs() {
        // Paper on a dark desk, the light falling off to the right; a drawing between two paragraphs.
        val w = 480
        val h = 640
        val lines = lines(100f, 400f, 120f, 6) + lines(100f, 400f, 420f, 6)
        val gray = page(w, h) { x, y ->
            val paper = x in 50 until 430 && y in 60 until 590
            val drawn = (x in 180..300 && y in 280..360) && (x < 186 || x > 294 || y < 286 || y > 354 || x - 180 == y - 280)
            val v = if (!paper) 60 else if (drawn || inked(lines, x, y)) 50 else 235
            v * (640 - x / 2) / 640
        }
        val page = ScanPages.page(ScanPage(w.toFloat(), h.toFloat(), lines, gray, photo = true))
        assertEquals(12, page.lines.size)
        assertEquals("the drawing alone", 1, page.boxCount)
        assertEquals(180f, page.boxes[0], 8f)
        assertEquals(360f, page.boxes[3], 8f)
    }

    @Test fun aShapeReadAsALetterDoesNotCutItsDrawingInTwo() {
        // A box with an upright bar through it, read as a "T"; and a drop cap, a letter with nothing going on past it.
        val words = lines(100f, 400f, 60f, 5) + lines(100f, 400f, 460f, 5)
        val shape = TextLine(200f, 240f, 280f, 340f, 320f, 90f, "T", null)
        val cap = TextLine(40f, 460f, 80f, 500f, 498f, 42f, "O", null)
        val gray = page(480, 640) { x, y ->
            val box = x in 140..340 && y in 220..360 && (x < 146 || x > 334 || y < 226 || y > 354 || y in 285..291)
            val bar = x in 236..244 && y in 226..354
            val letter = x in 44..76 && y in 464..496 && (x < 50 || x > 70 || y < 470 || y > 490)
            if (box || bar || letter || inked(words, x, y)) 30 else 240
        }
        val page = ScanPages.page(ScanPage(480f, 640f, words + shape + cap, gray))
        assertEquals("one drawing, and the drop cap no picture", 1, page.boxCount)
        assertEquals(140f, page.boxes[0], 8f)
        assertEquals(340f, page.boxes[2], 8f)
    }

    @Test fun lightWordsOnADarkScreenAreReadAndItsStatusBarLeftOut() {
        val w = 480
        val h = 1000
        val clock = TextLine(20f, 12f, 60f, 28f, 25f, 16f, "12:41", null)
        val words = lines(20f, 440f, 420f, 12)
        // The battery at the top, a smooth picture as wide as the screen, then the words.
        val gray = page(w, h) { x, y ->
            when {
                x in 420..450 && y in 12..28 -> 230
                y in 100 until 320 -> 90 + (y - 100) / 3
                inked(words, x, y) -> 220
                else -> 18
            }
        }
        val page = ScanPages.page(ScanPage(w.toFloat(), h.toFloat(), listOf(clock) + words, gray, photo = true))
        assertEquals(words.map { it.text }, page.lines.map { it.text })
        assertEquals("the picture, whole, and not the battery", 1, page.boxCount)
        assertEquals(100f, page.boxes[1], 8f)
        assertEquals(320f, page.boxes[3], 8f)
    }

    @Test fun aPhotoWithNoTextIsShownWhole() {
        val gray = page(300, 200) { x, y -> 90 + (x + y) / 5 }
        val sign = TextLine(100f, 80f, 140f, 100f, 96f, 20f, "STOP", null)
        for (lines in listOf(emptyList(), listOf(sign))) {
            val page = ScanPages.page(ScanPage(300f, 200f, lines, gray, photo = true))
            assertEquals(0, page.lines.size)
            assertEquals(listOf(0f, 0f, 300f, 200f), page.boxes.toList())
            assertEquals(PageText.IMAGE, page.boxKinds.single().toInt())
        }
    }

    private fun page(w: Int, h: Int, at: (Int, Int) -> Int) = GrayPage(w, h, ByteArray(w * h) { at(it % w, it / w).toByte() })

    private fun lines(left: Float, right: Float, top: Float, n: Int) = List(n) { i ->
        val y = top + i * 22f
        TextLine(left, y, right, y + 14f, y + 11f, 14f, "Line $i of the words that fill the page from side to side", null)
    }

    /** Where the letters of `lines` are: strokes with paper between them, off the line's box a little at top and foot. */
    private fun inked(lines: List<TextLine>, x: Int, y: Int): Boolean = lines.any { x > it.left && x < it.right && y > it.top + 2 && y < it.bottom - 2 } && x % 4 == 0

    /** A page of lines of words that lean `degrees`. */
    private fun written(degrees: Double): GrayPage {
        val t = Math.tan(Math.toRadians(degrees))
        return page(600, 800) { x, y ->
            val row = y - x * t
            if (x in 50..550 && y in 60..740 && Math.floorMod(Math.floor(row).toInt(), 24) < 9 && x % 9 != 0 && (x / 9) % 6 != 0) 40 else 240
        }
    }

    /** A JPEG's first markers: what says its size. */
    private fun jpeg(w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun b(vararg v: Int) { for (x in v) out.write(x) }
        b(0xFF, 0xD8, 0xFF, 0xC0, 0, 17, 8, h shr 8, h and 255, w shr 8, w and 255, 3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1)
        b(0xFF, 0xDA, 0, 12, 3, 1, 0, 2, 0x11, 3, 0x11, 0, 63, 0, 1, 2, 3, 0xFF, 0xD9)
        return out.toByteArray()
    }
}
