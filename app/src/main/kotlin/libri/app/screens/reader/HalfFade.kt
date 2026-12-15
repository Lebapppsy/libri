package libri.app.screens.reader

import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import libri.app.kit.Tokens

/**
 * Day to night or back without the page flashing: a picture of the page is laid over it while the new look is made
 * under it, then fades once the page shows the new look whole. Without a picture the look changes at once.
 */
internal class HalfFade(private val screen: ReaderScreen) {
    private var fading: View? = null

    fun switchHalf(apply: () -> Unit) {
        if (fading != null) { apply(); return }
        // The window fades as a whole; the page's part of the same shot stays over the page until its new look is ready.
        screen.host.fadeLook { shot ->
            if (screen.closed) return@fadeLook
            val w = screen.page.width
            val h = screen.page.height
            val at = IntArray(2)
            screen.page.getLocationInWindow(at)
            val part = if (shot == null || w <= 0 || h <= 0 || at[0] < 0 || at[1] < 0 || at[0] + w > shot.width || at[1] + h > shot.height) null
                else try { Bitmap.createBitmap(shot, at[0], at[1], w, h) } catch (e: OutOfMemoryError) { null }
            if (part == null) { apply(); return@fadeLook }
            val cover = ImageView(screen.root.context).apply {
                setImageBitmap(part)
                scaleType = ImageView.ScaleType.FIT_XY
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            fading = cover
            screen.root.addView(cover, screen.root.indexOfChild(screen.page) + 1, FrameLayout.LayoutParams(w, h))
            apply()
            screen.page.whenLookReady {
                cover.animate().alpha(0f).setDuration(Tokens.ms(HALF_FADE_MS)).withEndAction {
                    screen.root.removeView(cover)
                    if (fading === cover) fading = null
                }
            }
        }
    }

    private companion object {
        const val HALF_FADE_MS = 200L
    }
}
