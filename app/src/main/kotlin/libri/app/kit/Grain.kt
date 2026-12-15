package libri.app.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import java.util.Random

/**
 * The look's paper grain over the screens: a tile of fine specks, some darker and some lighter than the surface so it
 * reads by day and by night. A book's own screens take none: their page has its own paper.
 */
object Grain {
    private var tile: Bitmap? = null

    /** Null when the style has none. */
    fun drawable(context: Context, palette: Palette): Drawable? {
        // None with E-ink: specks are noise on an e-ink panel.
        val strength = if (Tokens.still) 0f else Style.of(palette.dark).grain
        if (strength <= 0f) return null
        val bitmap = tile ?: make().also { tile = it }
        return BitmapDrawable(context.resources, bitmap).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            alpha = (strength * MOST * 255).toInt().coerceIn(0, 255)
        }
    }

    /** The grain inside a panel's shape (a sheet, the drawer), not over the room for its shadow. */
    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, palette: Palette) {
        val strength = if (Tokens.still) 0f else Style.of(palette.dark).grain
        if (strength <= 0f) return
        val bitmap = tile ?: make().also { tile = it }
        if (paintFor !== bitmap) {
            paintFor = bitmap
            paint.shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        paint.alpha = (strength * MOST * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var paintFor: Bitmap? = null

    fun over(view: View, palette: Palette, paper: Boolean) {
        view.foreground = if (paper) null else drawable(view.context, palette)
    }

    /** Each pixel a speck, dark or light, of a random strength; the same every time (a fixed seed). */
    private fun make(): Bitmap {
        val n = SIZE
        val pixels = IntArray(n * n)
        val random = Random(SEED)
        for (i in pixels.indices) {
            val v = random.nextInt(256)
            pixels[i] = if (v < 128) ((128 - v) * 2 - 1).coerceIn(0, 255) shl 24 else ((((v - 128) * 2) shl 24) or 0xFFFFFF)
        }
        return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    }

    private const val SIZE = 160
    private const val SEED = 7L
    /** The grain's strength at the knob's top. */
    private const val MOST = 0.35f
}
