package libri.core

import libri.core.platform.MemoryStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The "memory storage" cases of test/idb-storage.test.ts (the IndexedDB ones went with IndexedDB). */
class MemoryStorageTest {
    @Test fun storesReadsOverwritesAndDeletes() {
        val s = MemoryStorage()
        assertNull(s.get("books", "a"))
        s.put("books", "a", mapOf("title" to "One"))
        assertEquals(mapOf("title" to "One"), s.get("books", "a"))
        s.put("books", "a", mapOf("title" to "Two"))
        assertEquals(mapOf("title" to "Two"), s.get("books", "a"))
        s.delete("books", "a")
        assertNull(s.get("books", "a"))
    }

    @Test fun keepsStoresApart() {
        val s = MemoryStorage()
        s.put("books", "x", 1)
        s.put("positions", "x", 2)
        // Numbers come back as the database gives them: as Double.
        assertEquals(1.0, s.get("books", "x"))
        assertEquals(2.0, s.get("positions", "x"))
    }

    @Test fun listsByPrefixInKeyOrderAndDeletesByPrefix() {
        val s = MemoryStorage()
        s.put("bookmarks", "b1:2", "second")
        s.put("bookmarks", "b1:1", "first")
        s.put("bookmarks", "b10:1", "other book")
        s.put("bookmarks", "b2:1", "another")
        assertEquals(listOf("first", "second"), s.all("bookmarks", "b1:"))
        assertEquals(4, s.all("bookmarks").size)
        s.deletePrefix("bookmarks", "b1:")
        assertEquals(listOf("other book", "another"), s.all("bookmarks"))
    }

    @Test fun returnsCopiesNotLiveObjects() {
        val s = MemoryStorage()
        val list = mutableListOf(1, 2)
        s.put("settings", "k", mapOf("list" to list))
        list.add(3)
        val read = s.get("settings", "k") as Map<*, *>
        assertEquals(listOf(1.0, 2.0), read["list"])
    }
}
