package libri.app.screens.library

import android.content.Context
import android.view.ViewGroup
import libri.app.kit.TopRow

/** The shelf's head: the top row, or the picking row in its place while books are picked. */
internal class ShelfHead(context: Context, private val rows: List<TopRow>) : ViewGroup(context) {
    init {
        clipChildren = false
        clipToPadding = false
        for (r in rows) addView(r)
    }

    /** The air under the row shown, in px (TopRow.airUnder). */
    val airUnder: Int get() = rows.lastOrNull { it.visibility != GONE }?.airUnder ?: 0

    /** The status bar's height and the screen's side insets, in px. */
    fun inset(top: Int, left: Int, right: Int) {
        for (r in rows) r.inset(top, left, right)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        var h = 0
        for (r in rows) if (r.visibility != GONE) {
            r.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), free)
            h += r.measuredHeight
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = 0
        for (row in rows) if (row.visibility != GONE) {
            row.layout(0, y, width, y + row.measuredHeight)
            y += row.measuredHeight
        }
    }
}
