package libri.app

import libri.app.store.Made
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * What the app made from a book and can make again (store/Made): read back as written, kept apart by kind and inside its
 * own folder whatever a key holds, dropped with its book and no other, trimmed by least recent use, and never an error.
 */
class MadeTest {
    @get:Rule val temp = TemporaryFolder()

    private val root by lazy { File(temp.root, "made") }
    private val made by lazy { Made(root) }

    private fun bytes(text: String) = text.toByteArray()

    @Test fun whatIsPutIsGotBackAndWhatWasNeverPutIsNothing() {
        made.put("index", "b1-100-200-wide", bytes("pages of b1"))
        assertArrayEquals(bytes("pages of b1"), made.get("index", "b1-100-200-wide"))
        assertNull(made.get("index", "b1-100-200-narrow"))
        assertNull(made.get("sizes", "b1-100-200-wide"))
    }

    @Test fun theSameKeyUnderTwoKindsIsTwoThings() {
        made.put("index", "b1-100-200", bytes("an index"))
        made.put("sizes", "b1-100-200", bytes("page sizes"))
        assertArrayEquals(bytes("an index"), made.get("index", "b1-100-200"))
        assertArrayEquals(bytes("page sizes"), made.get("sizes", "b1-100-200"))
    }

    @Test fun aKeyWithSlashesOrOddSignsStaysInsideTheFolderAndIsFoundAgain() {
        val key = "../../outside/b1:wide|serif 18px"
        made.put("index", key, bytes("kept inside"))
        assertArrayEquals(bytes("kept inside"), made.get("index", key))
        // Nothing beside the folder, and one plain file in the kind's folder.
        assertEquals(listOf("made"), temp.root.list()!!.toList())
        val inKind = File(root, "index").listFiles()!!
        assertEquals(1, inKind.size)
        assertTrue(inKind[0].isFile)
    }

    @Test fun noHalfWrittenFileIsLeftBehind() {
        made.put("index", "b1-1-2", bytes("whole"))
        assertEquals(listOf("b1-1-2"), File(root, "index").list()!!.toList())
    }

    @Test fun droppingABookTakesItsOwnKeysInEveryKindAndNoOtherBooks() {
        for ((kind, key) in listOf(
            "index" to "b1", "index" to "b1-100-200-wide", "sizes" to "b1-100-200",
            "index" to "b12-100-200", "index" to "b1x-5-6", "sizes" to "other-1-2",
        )) made.put(kind, key, bytes(key))
        made.drop("b1")
        assertNull(made.get("index", "b1"))
        assertNull(made.get("index", "b1-100-200-wide"))
        assertNull(made.get("sizes", "b1-100-200"))
        // A book whose id only begins the same keeps what was made for it.
        assertNotNull(made.get("index", "b12-100-200"))
        assertNotNull(made.get("index", "b1x-5-6"))
        assertNotNull(made.get("sizes", "other-1-2"))
    }

    @Test fun droppingABookWhoseIdHasOddSignsFindsItsKeysAsTheyWereWritten() {
        made.put("index", "shelf/b:1-100-200", bytes("odd id"))
        made.put("index", "shelf/b:10-100-200", bytes("another book"))
        made.drop("shelf/b:1")
        assertNull(made.get("index", "shelf/b:1-100-200"))
        assertNotNull(made.get("index", "shelf/b:10-100-200"))
    }

    @Test fun trimmingDropsWhatWasUsedLongestAgoUntilUnderTheLimit() {
        for (key in listOf("a", "b", "c")) made.put("index", key, ByteArray(100))
        // Made long ago in this order; then "a" read, which counts as a use.
        File(root, "index/a").setLastModified(1_000_000_000L)
        File(root, "index/b").setLastModified(2_000_000_000L)
        File(root, "index/c").setLastModified(3_000_000_000L)
        assertNotNull(made.get("index", "a"))
        made.trim(250)
        assertEquals(setOf("a", "c"), File(root, "index").list()!!.toSet())
        made.trim(100)
        assertEquals(setOf("a"), File(root, "index").list()!!.toSet())
    }

    @Test fun trimmingAFolderAlreadyAtTheLimitDropsNothing() {
        for (key in listOf("a", "b", "c")) made.put("index", key, ByteArray(100))
        made.put("sizes", "a", ByteArray(50))
        made.trim(350)
        assertEquals(3, File(root, "index").list()!!.size)
        assertEquals(1, File(root, "sizes").list()!!.size)
    }

    @Test fun aFolderThatCannotBeWrittenIsNoErrorAndHoldsNothing() {
        // The cache's place is a file, not a folder: nothing can be written under it.
        val blocked = temp.newFile("blocked")
        val store = Made(blocked)
        store.put("index", "b1-1-2", bytes("lost"))
        assertNull(store.get("index", "b1-1-2"))
        store.drop("b1")
        store.trim(0)
        assertTrue(blocked.isFile)
    }
}
