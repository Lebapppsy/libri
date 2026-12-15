package libri.core.reader

/**
 * Which books stay open after their reader closes: at most [most], newest first, each for [keepMs] after it was handed
 * back, together holding at most [mostBytes] (`sizeOf`; a book that alone holds more is not kept). One book at a time is
 * read ahead, never one open in a reader. `later` runs a task on this thread after so many ms. Main thread only.
 */
class KeptShelf<T : Any>(
    private val most: Int,
    private val keepMs: Long,
    private val now: () -> Long,
    private val later: (Long, () -> Unit) -> Unit,
    private val sizeOf: (T) -> Long = { 0L },
    private val mostBytes: Long = Long.MAX_VALUE,
    private val close: (T) -> Unit,
) {
    private class Entry<T>(val key: String, val item: T, val at: Long, val bytes: Long)

    private val kept = ArrayList<Entry<T>>()
    /** Keys of the books open in a reader now. */
    private val open = HashSet<String>()
    /** Keys of books found too big to keep: not read ahead again only to be closed. */
    private val tooBig = HashSet<String>()
    /** The key being read ahead. */
    private var warming: String? = null

    val size: Int get() = kept.size

    fun isOpen(key: String): Boolean = key in open

    fun has(key: String): Boolean = kept.any { it.key == key }

    /** The kept book of `key`, taken out for its reader, or null; the book counts as open either way. */
    fun take(key: String): T? {
        expire()
        open += key
        val i = kept.indexOfFirst { it.key == key }
        return if (i < 0) null else kept.removeAt(i).item
    }

    /** A reader done with its book hands it back; a kept copy of the same book goes, and the oldest past [most]. */
    fun keep(key: String, item: T) {
        open -= key
        putBack(key, item)
    }

    /** Files `item` as the newest kept, leaving it open or not: for an unused copy coming back, or a read-ahead's. */
    fun putBack(key: String, item: T) {
        expire()
        val same = kept.filter { it.key == key && it.item !== item }
        kept.removeAll(same)
        same.forEach { close(it.item) }
        val bytes = sizeOf(item)
        if (bytes > mostBytes) { tooBig += key; close(item); return }
        kept.add(0, Entry(key, item, now(), bytes))
        while (kept.size > most || kept.sumOf { it.bytes } > mostBytes) close(kept.removeAt(kept.size - 1).item)
        // Expires on time even when no book is opened or handed back meanwhile.
        later(keepMs + 1) { expire() }
    }

    /** A reader's closing begins: the book is handed back at once, so opening it again meanwhile finds it kept. */
    fun leaving(key: String, item: T?) {
        if (item != null) keep(key, item) else release(key)
    }

    /** `bytes`: at least what the book will hold, as far as is known before it is read. */
    fun mayReadAhead(key: String, bytes: Long = 0L): Boolean = warming == null && key !in open && !has(key) && bytes <= mostBytes && key !in tooBig

    fun readingAhead(key: String) {
        warming = key
    }

    /** The read-ahead ended: its copy, if made, is kept (a reader that opened the book meanwhile keeps its own). */
    fun readAheadDone(key: String, item: T?) {
        warming = null
        if (item != null) putBack(key, item)
    }

    /** A reader done with the book of `key` that kept nothing of it. */
    fun release(key: String) {
        open -= key
    }

    /** A kept book its reader could not use after all: closed, and not open. */
    fun discard(key: String, item: T) {
        open -= key
        close(item)
    }

    /** A taken book whose file changed since: closed, but still open, as its reader opens the file instead. */
    fun stale(item: T) = close(item)

    fun drop() {
        val all = kept.map { it.item }
        kept.clear()
        all.forEach(close)
    }

    fun expire() {
        val t = now()
        val old = kept.filter { t - it.at > keepMs }
        kept.removeAll(old)
        old.forEach { close(it.item) }
    }
}
