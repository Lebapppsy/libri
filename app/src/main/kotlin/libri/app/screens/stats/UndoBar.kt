package libri.app.screens.stats

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import libri.app.kit.noteCard
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.WideKey
import libri.app.kit.libri

/**
 * Words and Undo on a card `topMargin` down, clear of the keys at the foot. `gone` is told only when its time runs out.
 * Returns how to take it away now. Main thread.
 */
internal fun showUndoBar(parent: FrameLayout, words: String, topMargin: Int, gone: () -> Unit = {}, run: () -> Unit): () -> Unit {
    val context = parent.context
    val app = context.libri
    val undo = WideKey(context, Strings.Share.UNDO, chevron = false).also { it.strong = true }
    val box = noteCard(context, words, undo).apply { isClickable = true }
    var gone = false
    val remove = { if (!gone) { gone = true; parent.removeView(box) } }
    val side = Tokens.dp(context, Tokens.SIDE)
    parent.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
        leftMargin = side
        rightMargin = side
        this.topMargin = topMargin
    })
    // Five seconds, or longer where Android's "Time to take action" asks.
    val cancelTimer = app.threads.later(Tokens.readingTime(context, 5000L, act = true)) { remove(); gone() }
    undo.onTap { cancelTimer(); remove(); run() }
    return { cancelTimer(); remove() }
}
