package libri.app.kit

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.RectF

/**
 * Covers a little darker by night, so a bright cover does not glare on the dark shelf. On screen only: the pictures
 * made to share keep their covers as they are.
 */
object CoverDim {
    /** About 84% of each color's light. */
    private val NIGHT: ColorFilter = LightingColorFilter(0xFFD6D6D6.toInt(), 0)
    private const val OVER = 0x29000000
    private val shade = Paint().apply { color = OVER }

    fun filter(dark: Boolean): ColorFilter? = if (dark) NIGHT else null

    /** By night, the same dim laid over a made cover's `box`. */
    fun over(canvas: Canvas, box: RectF, dark: Boolean) {
        if (dark) canvas.drawRect(box, shade)
    }
}
