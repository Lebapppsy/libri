package libri.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** test/format.test.ts */
class FormatTest {
    private fun bytes(vararg parts: Any): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (p in parts) when (p) {
            is String -> out.write(p.toByteArray(Charsets.UTF_8))
            is IntArray -> for (b in p) out.write(b)
            is ByteArray -> out.write(p)
            else -> error("not a part: $p")
        }
        return out.toByteArray()
    }

    /** A ZIP local file header for a stored entry, followed by its data. */
    private fun zipEntry(name: String, data: String, extra: Int = 0): ByteArray {
        val header = ByteArray(30)
        "PK\u0003\u0004".forEachIndexed { i, c -> header[i] = c.code.toByte() }
        header[26] = name.length.toByte()
        header[28] = extra.toByte()
        return bytes(header, name, ByteArray(extra), data)
    }

    private val epub = zipEntry("mimetype", "application/epub+zip")
    private val plainZip = zipEntry("page001.jpg", "ÿØÿ")
    private val pdf = bytes("%PDF-1.7\n%âãÏÓ\n1 0 obj")
    private val mobi = bytes(ByteArray(60), "BOOKMOBI", ByteArray(20))
    private val fb2 = bytes("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\">")
    private val m4b = bytes(intArrayOf(0, 0, 0, 0x20), "ftypM4B ", intArrayOf(0, 0, 2, 0))
    private val mp3Id3 = bytes("ID3", intArrayOf(4, 0, 0, 0, 0, 0, 0))
    private val mp3Frame = bytes(intArrayOf(0xff, 0xfb, 0x90, 0x64), ByteArray(12))

    // describe('formatFromName')

    @Test fun formatFromNameGivesTheFormat() { // it.each('%s -> %s')
        val cases = listOf(
            "Moby Dick.epub" to "epub",
            "MANUAL.PDF" to "pdf",
            "book.azw" to "mobi",
            "book.mobi" to "mobi",
            "tale.fb2" to "fb2",
            "tale.fb2.zip" to "fbz",
            "tale.fbz" to "fbz",
            "comic.cbz" to "cbz",
            "audiobook.m4b" to "m4b",
            "part.m4a" to "m4b",
            "01 - Chapter.mp3" to "mp3",
        )
        for ((name, format) in cases) assertEquals(name, format, formatFromName(name))
    }

    @Test fun formatFromNameRejects() { // it.each('rejects %j')
        for (name in listOf("notes.txt", "archive.zip", "no-extension", "trailing.", "", ".epub.bak")) assertNull(name, formatFromName(name))
    }

    // describe('sniffFormat')

    @Test fun findsAnEpubByItsMimetypeEntryWhateverTheName() {
        assertEquals("epub", sniffFormat(epub, "book.epub"))
        assertEquals("epub", sniffFormat(epub, "renamed.zip"))
        assertEquals("epub", sniffFormat(epub))
    }

    @Test fun skipsTheExtraFieldBeforeTheMimetypeData() {
        assertEquals("epub", sniffFormat(zipEntry("mimetype", "application/epub+zip", 4)))
    }

    @Test fun usesTheNameToTellOtherZipBooksApart() {
        assertEquals("cbz", sniffFormat(plainZip, "comic.cbz"))
        assertEquals("fbz", sniffFormat(plainZip, "tale.fb2.zip"))
        assertEquals("epub", sniffFormat(plainZip, "broken-mimetype.epub"))
        // A plain zip is a comic (a chapter of manga comes as a zip of its pictures), unless a FictionBook is first in it.
        assertEquals("cbz", sniffFormat(plainZip, "chapter 12.zip"))
        assertEquals("cbz", sniffFormat(plainZip, "CHAPTER.ZIP"))
        assertEquals("fbz", sniffFormat(zipEntry("tale.fb2", "<?xml"), "tale.zip"))
        // Not by its bytes alone: a zip with no name to go by stays unknown.
        assertNull(sniffFormat(plainZip, "photos"))
    }

    @Test fun letsMagicBytesWinOverAWrongExtension() {
        assertEquals("pdf", sniffFormat(pdf, "mislabeled.epub"))
        assertEquals("epub", sniffFormat(epub, "mislabeled.pdf"))
    }

    @Test fun acceptsAPdfHeaderAfterLeadingJunk() {
        assertEquals("pdf", sniffFormat(bytes(ByteArray(200), "%PDF-1.4"), "x.pdf"))
    }

    @Test fun recognizesMobiKf8Fb2AndTheAudioFormats() {
        assertEquals("mobi", sniffFormat(mobi, "book.azw3"))
        assertEquals("fb2", sniffFormat(fb2, "tale.fb2"))
        assertEquals("m4b", sniffFormat(m4b, "book.m4b"))
        assertEquals("mp3", sniffFormat(mp3Id3, "a.mp3"))
        assertEquals("mp3", sniffFormat(mp3Frame))
    }

    @Test fun fallsBackToTheNameOnlyWhenThereAreTooFewBytesToJudge() {
        assertEquals("epub", sniffFormat(ByteArray(0), "book.epub"))
        assertNull(sniffFormat(bytes("garbage here, not a book"), "book.epub"))
    }

    @Test fun leavesAzw3OutAndTellsARealRarApart() { // AZW3 and CB7 are not read; a CBR only when it is really a ZIP
        assertTrue(BOOK_EXTENSIONS.contains("cbr"))
        assertFalse(BOOK_EXTENSIONS.contains("azw3"))
        assertNull(formatFromName("book.azw3"))
        assertTrue(isRar(rar))
        assertFalse(isRar(plainZip))
    }

    private val rar = bytes("Rar!", intArrayOf(0x1a, 0x07, 0x00), ByteArray(20))
    private val emptyZip = bytes("PK", intArrayOf(5, 6), ByteArray(18))

    @Test fun takesAComicThatIsAZipAsACbzWhateverItsName() {
        assertEquals("cbz", formatFromName("x.cbr"))
        assertEquals("cbz", sniffFormat(plainZip, "x.cbr"))
        assertEquals("cbz", sniffFormat(plainZip, "x.CBR"))
        assertEquals("cbz", sniffFormat(plainZip, "x.cbz"))
        assertEquals("cbz", sniffFormat(emptyZip, "x.cbr"))
        assertEquals("cbz", sniffFormat(emptyZip, "x.cbz"))
    }

    @Test fun leavesARealRarComicOutUnderEitherName() {
        assertNull(sniffFormat(rar, "x.cbr"))
        assertNull(sniffFormat(rar, "x.CBR"))
        assertNull(sniffFormat(rar, "x.cbz"))
    }

    @Test fun readsAComicThatIsNeitherAsADamagedCbz() { // too short to tell, or other bytes: read as a CBZ, it fails as a broken one does
        for (name in listOf("x.cbr", "x.cbz")) {
            assertEquals(name, "cbz", sniffFormat(bytes("PK", intArrayOf(3)), name))
            assertEquals(name, "cbz", sniffFormat(ByteArray(0), name))
            assertEquals(name, "cbz", sniffFormat(bytes("Just some plain text, not an archive."), name))
            assertEquals(name, "cbz", sniffFormat(pdf, name))
        }
    }

    @Test fun returnsNullForUnknownContent() {
        assertNull(sniffFormat(bytes("Just some plain text in a file."), "notes.txt"))
    }

    // describe('isBookFormat')

    @Test fun separatesBooksFromAudio() {
        assertTrue(isBookFormat("epub"))
        assertTrue(isBookFormat("cbz"))
        assertFalse(isBookFormat("m4b"))
        assertFalse(isBookFormat("mp3"))
    }
}
