package libri.app.screens.player

import libri.app.kit.Key
import libri.app.kit.Strings
import libri.core.model.AudioBookmark
import kotlin.math.abs

/**
 * The player's bookmarks: the top row's key is solid while the place is at a bookmark or one was just made; a press
 * there removes that bookmark, anywhere else marks this moment.
 */
internal class PlayerBookmarks(private val screen: PlayerScreen, private val key: Key) {
    var marked = false
        private set
    private var flashing = false

    fun show() {
        marked = here() != null
        paint()
    }

    private fun paint() {
        key.solid = marked || flashing
        key.accent = marked || flashing
    }

    fun toggle() {
        val s = screen.state ?: return
        val app = screen.app
        val id = screen.id
        val near = here()
        if (near != null) {
            remove(near.id) { screen.host.toast(Strings.Player.BOOKMARK_REMOVED) }
            return
        }
        val chapter = screen.chapterNow()?.chapter?.title ?: ""
        app.threads.load({ app.audiobooks.addBookmark(id, s.index, s.positionMs, chapter); app.audiobooks.bookmarks(id) }) { marks ->
            screen.host.toast(Strings.Player.BOOKMARK_ADDED)
            screen.bookmarks = marks
            flashing = true
            paint()
            key.postDelayed({ flashing = false; paint() }, FLASH_MS)
            screen.render()
        }
    }

    fun remove(markId: String, done: () -> Unit) {
        val app = screen.app
        app.threads.load({ app.audiobooks.removeBookmark(screen.id, markId); app.audiobooks.bookmarks(screen.id) }) { marks ->
            screen.bookmarks = marks
            screen.render()
            done()
        }
    }

    private fun here(): AudioBookmark? {
        val s = screen.state ?: return null
        return bookmarkAt(screen.bookmarks, s.index, s.positionMs)
    }

    private companion object {
        /** How long a bookmark just made keeps its key solid, in ms. */
        const val FLASH_MS = 1200L
    }
}

/** Of `marks`, the nearest one in file `index` within 5 seconds of `positionMs`, if any. */
internal fun bookmarkAt(marks: List<AudioBookmark>, index: Int, positionMs: Long): AudioBookmark? {
    var best: AudioBookmark? = null
    for (mark in marks) {
        val off = abs(mark.positionMs - positionMs)
        if (mark.index == index && off <= 5000 && (best == null || off < abs(best.positionMs - positionMs))) best = mark
    }
    return best
}
