package libri.core

import libri.core.library.ShelfFilter
import libri.core.library.ShelfSort
import libri.core.library.shelfDiffers
import libri.core.library.shelfType
import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.parseSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Read shelf's file-type filter. */
class ShelfTypesTest {
    @Test fun kindsFoldTogether() {
        assertEquals("fb2", shelfType("fbz"))
        assertEquals("mobi", shelfType("azw"))
        assertEquals("epub", shelfType("epub"))
    }

    @Test fun hiddenTypesAreKeptAndCleaned() {
        val saved = DEFAULT_SETTINGS.copy(shelfHiddenTypes = listOf("pdf", "cbz")).toJson()
        assertEquals(listOf("pdf", "cbz"), parseSettings(saved).shelfHiddenTypes)
        val odd = DEFAULT_SETTINGS.toJson() + ("shelfHiddenTypes" to listOf("pdf", "pdf", "exe", 3))
        assertEquals(listOf("pdf"), parseSettings(odd).shelfHiddenTypes)
        assertEquals(emptyList<String>(), parseSettings(emptyMap<String, Any?>()).shelfHiddenTypes)
    }

    @Test fun hiddenTypesCountAsAFilter() {
        assertFalse(shelfDiffers(ShelfSort.RECENT, false, ShelfFilter.ALL).filter)
        assertTrue(shelfDiffers(ShelfSort.RECENT, false, ShelfFilter.ALL, listOf("pdf")).filter)
    }
}
