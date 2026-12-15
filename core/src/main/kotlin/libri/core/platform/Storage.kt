package libri.core.platform

/**
 * The library's records, each a JSON value (libri.core.util.Json) under a key. Store names and keys must stay as they
 * are (docs/DATA.md). A read may hand back any older shape, so callers check every field (libri.core.util.Record). A
 * book's records use keys `<bookId>:<id>`. Calls may block; they are made off the main thread.
 */
interface Storage {
    fun get(store: String, key: String): Any?
    fun put(store: String, key: String, value: Any?)

    /** In one transaction. */
    fun putMany(store: String, entries: List<Pair<String, Any?>>)
    fun delete(store: String, key: String)
    fun deletePrefix(store: String, prefix: String)

    /** Values whose key starts with `prefix`, in key order. */
    fun all(store: String, prefix: String = ""): List<Any?>

    /** In key order. */
    fun entries(store: String): List<Pair<String, Any?>>
    fun keys(store: String): List<String>

    companion object {
        const val BOOKS = "books"
        const val POSITIONS = "positions"
        const val BOOKMARKS = "bookmarks"
        const val HIGHLIGHTS = "highlights"
        const val SETTINGS = "settings"
        const val FOLDERS = "folders"
        const val AUDIOBOOKS = "audiobooks"
        val STORES = listOf(BOOKS, POSITIONS, BOOKMARKS, HIGHLIGHTS, SETTINGS, FOLDERS, AUDIOBOOKS)
    }
}
