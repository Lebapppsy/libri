package libri.core

import libri.core.library.ShelfBook
import libri.core.library.bookKey
import libri.core.library.likelyCopy
import libri.core.library.plainWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The copies.ts case of test/library.test.ts ("a second copy of a book"). */
class CopiesTest {
    @Test fun namesTheShelfBookAFileIsLikelyAnotherCopyOfByItsTitleOrFileName() {
        val shelf = listOf(
            ShelfBook("f", "Frankenstein", "Mary Shelley", "frankenstein.epub"),
            ShelfBook("i", "The Iliad", "Homer", "iliad-caroline.epub"),
            ShelfBook("x", "It", "Stephen King", "it.epub"),
        )
        assertEquals("f", likelyCopy("mary-shelley_frankenstein.azw3", shelf)?.id)
        assertEquals("f", likelyCopy("Frankenstein.pdf", shelf)?.id)
        assertEquals("f", likelyCopy("frankenstein_shelley.mobi", shelf)?.id)
        assertEquals("i", likelyCopy("The Iliad.fb2.zip", shelf)?.id)
        assertEquals("i", likelyCopy("iliad_caroline.pdf", shelf)?.id)
        // Not the same book; a short title never guesses.
        assertNull(likelyCopy("frankenstein-unbound.epub", shelf))
        assertNull(likelyCopy("it.pdf", shelf))
        assertEquals("elogedelombre", plainWords("Éloge de l’ombre"))
        assertEquals(bookKey("Iliad", "homer"), bookKey("The Iliad", "Homer"))
        assertEquals(bookKey("Frankenstein", "Mary Shelley"), bookKey("Frankenstein; Or, The Modern Prometheus", "Mary Wollstonecraft Shelley"))
        assertNotEquals(bookKey("Persuasion", "Someone Else"), bookKey("Persuasion", "Jane Austen"))
    }
}
