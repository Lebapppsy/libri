package libri.app.kit

import android.graphics.Canvas

/**
 * The look of the chosen option in every choice of one: pressed in, its words or icon in the ink, semi-bold. A part
 * that is a key of its own is sunk and keeps its frame, the inset frame inside it ([box]); one drawn inside a raised
 * track is pressed in with the inset frame alone ([inset]), so it is never framed twice.
 */
object Chosen {
    /** The chosen option's words' weight; the others' is 500. */
    const val WEIGHT = 600

    fun on(p: Palette): Int = p.ink

    /** A chosen option inside a track, pressed in; in a look of boxes the inset frame is its one line. */
    fun inset(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, corner: Float, p: Palette, density: Float) {
        if (Style.of(p.dark).boxOn) Surface.shared.drawWithoutOutline(canvas, x, y, w, h, corner, Tokens.LIFT_KEY_WIDE * density, -1f, p, density)
        else Surface.shared.draw(canvas, x, y, w, h, corner, Tokens.LIFT_KEY_WIDE * density, -1f, p, density)
        box(canvas, x, y, w, h, corner, p, density)
    }

    /** In a look without shadows (Style.boxOn), the inset frame [ON_INSET_DP] inside the chosen shape; else nothing. */
    fun box(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, corner: Float, p: Palette, density: Float) {
        if (!Style.of(p.dark).boxOn) return
        val i = ON_INSET_DP * density
        Surface.shared.outlineBox(canvas, x + i, y + i, w - 2 * i, h - 2 * i, (corner - i).coerceAtLeast(0f), p, density)
    }

    /** How far inside a chosen shape its box stands, in dp. */
    private const val ON_INSET_DP = 4f
}
