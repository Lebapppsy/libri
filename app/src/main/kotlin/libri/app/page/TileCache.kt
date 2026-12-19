package libri.app.page

import android.graphics.Bitmap
import android.util.LruCache

/**
 * LRU bitmaps of page pictures by page, scale (the picture's width in px) and tile, shared by PDF and comics.
 * Dropped bitmaps are not recycled: a page already recorded may still draw one.
 */
class TileCache(maxBytes: Long) {
    private var most = maxBytes.coerceIn(8L shl 20, Int.MAX_VALUE.toLong())

    /** How many bytes it keeps at most. */
    val bytes: Long get() = most

    private val kept = object : LruCache<Long, Bitmap>(most.toInt()) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.allocationByteCount
    }

    /** Makes room for `bytes` if it keeps less (the screen grew: a foldable opened). Never shrinks. Main thread. */
    fun atLeast(bytes: Long) {
        val wanted = bytes.coerceIn(8L shl 20, Int.MAX_VALUE.toLong())
        if (wanted <= most) return
        most = wanted
        kept.resize(wanted.toInt())
    }

    fun get(page: Int, scale: Int, tile: Int): Bitmap? = kept.get(key(page, scale, tile))
    fun put(page: Int, scale: Int, tile: Int, bitmap: Bitmap) { kept.put(key(page, scale, tile), bitmap) }
    fun clear() = kept.evictAll()

    private fun key(page: Int, scale: Int, tile: Int): Long =
        (page.toLong() shl 32) or ((scale.toLong() and 0xFFFFFF) shl 8) or (tile.toLong() and 0xFF)
}
