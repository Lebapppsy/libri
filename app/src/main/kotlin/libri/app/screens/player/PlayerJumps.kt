package libri.app.screens.player

import android.content.Context
import android.view.View
import libri.app.kit.BackPill
import libri.app.kit.Strings
import libri.core.audio.formatTime
import libri.core.platform.PlayerState
import kotlin.math.abs
import kotlin.math.max

/**
 * The way back after a jump in the player (a chapter key, or the slider moved): a pill ("Back to Ch. 12 · 4:31", and a ×)
 * to where the first of a run of jumps left from. It stays through skips and more jumps, and goes once used, closed, or
 * when a chapter or bookmark is picked from the contents.
 */
internal class PlayerJumps(private val screen: PlayerScreen) {
    /** The file the first jump left from, or -1 for no way back; and the place in that file. */
    private var backIndex = -1
    private var backPositionMs = 0L
    private lateinit var pill: BackPill
    /** Where a slide of the slider leaves from, while a finger holds it. */
    private var slideFrom: PlayerState? = null
    private var slideChapter: PlayerScreen.Now? = null

    /** The pill, hidden until a jump; PlayerBody lays it out. */
    fun makePill(context: Context): BackPill {
        pill = BackPill(context, Strings.Player.BACK_CLOSE, { goBack() }, { drop() }).apply { visibility = View.GONE }
        return pill
    }

    /** A jump from `s` in `now` to `toMs` in file `toIndex`: offered as the way back unless one is, or it hardly moves. */
    fun leaving(s: PlayerState, now: PlayerScreen.Now, toIndex: Int, toMs: Long) {
        if (backIndex >= 0) return
        if (toIndex == s.index && abs(toMs - s.positionMs) <= NEAR_MS) return
        backIndex = s.index
        backPositionMs = s.positionMs
        val n = now.at + 1
        val time = formatTime(max(0L, s.positionMs - now.chapter.startMs))
        pill.text = Strings.Player.backTo(n, time)
        pill.shorter = Strings.Player.backToChapter(n)
        pill.contentDescription = Strings.Player.backToSpoken(n, screen.chapters.size, time)
        show()
    }

    /** A finger (or TalkBack) began moving the slider at `s`, in `now`. */
    fun slideStarts(s: PlayerState?, now: PlayerScreen.Now?) {
        slideFrom = s
        slideChapter = now
    }

    /** The slider let go at `toMs` in file `toIndex`: a jump from where the slide began. */
    fun slid(toIndex: Int, toMs: Long) {
        val s = slideFrom
        val now = slideChapter
        slideFrom = null
        slideChapter = null
        if (s != null && now != null) leaving(s, now, toIndex, toMs)
    }

    /** The way back goes (closed, or a place picked on purpose from the contents). */
    fun drop() {
        if (backIndex < 0) return
        backIndex = -1
        show()
    }

    private fun goBack() {
        val index = backIndex
        if (index < 0) return
        val at = backPositionMs
        drop()
        screen.seek(at, index)
    }

    /** The pill shows while there is a way back and the game is not over the cover. */
    fun show() {
        if (!::pill.isInitialized) return
        pill.visibility = if (backIndex >= 0 && !screen.game.open) View.VISIBLE else View.GONE
    }

    private companion object {
        /** A move this short is no jump to come back from, in ms (the chapter key's "near the start"). */
        const val NEAR_MS = 3000L
    }
}
