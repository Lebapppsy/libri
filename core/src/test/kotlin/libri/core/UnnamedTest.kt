package libri.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Report a problem's report holds no file's name: what is cut from a failure's message, and what stays. Made names. */
class UnnamedTest {
    @Test fun anAddressThePhoneGaveIsCut() {
        assertEquals("open failed for <file>", Unnamed.of("open failed for content://com.android.externalstorage.documents/document/primary%3ABooks%2FA%20Made%20Title.epub"))
        assertEquals("<file> is gone", Unnamed.of("file:///sdcard/Download/made.epub is gone"))
    }

    @Test fun aPathIsCutWithItsSpaces() {
        assertEquals(
            "java.io.FileNotFoundException: <file>: open failed: ENOENT (No such file or directory)",
            Unnamed.of("java.io.FileNotFoundException: /storage/emulated/0/Books/A Made Title.epub: open failed: ENOENT (No such file or directory)"),
        )
    }

    @Test fun aPathInsideABookIsCut() {
        assertEquals("<file> is larger than allowed", Unnamed.of("OEBPS/Text/A_Made_Title_split_000.xhtml is larger than allowed"))
    }

    @Test fun aNameEndingInABooksTypeIsCutBackToItsMark() {
        assertEquals("could not read: <file>", Unnamed.of("could not read: A Made Title, Part 2.m4b"))
        assertEquals("name=<file>, size 12", Unnamed.of("name=Another Made Book.fb2, size 12"))
        assertEquals("<file>", Unnamed.of("A Made Title (Unabridged).mp3"))
    }

    @Test fun libriOwnLinesAndJavasNamesStay() {
        val trace = "org.json.JSONException: Value x of type java.lang.String\n" +
            "\tat libri.engine.css.Style.of(Style.kt:12)\n" +
            "\tat libri.app.page.PdfPages.makeWhole(PdfPages.kt:170)\n" +
            "chapter 3 ran out of memory as it was laid out (15400219 bytes)\n" +
            "pairing: places found 5 of 5, bands 1.0, 412 sentences"
        assertEquals(trace, Unnamed.of(trace))
    }

    @Test fun nothingOfTheNameIsLeft() {
        val said = Unnamed.of("Exception: /storage/emulated/0/Audiobooks/Made Narrator/Made Book 01.mp3 (Permission denied)")
        assertFalse(said, said.contains("Made"))
    }
}
