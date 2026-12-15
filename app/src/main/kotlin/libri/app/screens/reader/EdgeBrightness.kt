package libri.app.screens.reader

import android.widget.FrameLayout
import libri.app.platform.AndroidSystem
import libri.app.shell.App

/**
 * The brightness slide along the page's sides. It starts from the level set, or under Auto from the phone's level now so
 * the screen does not jump; 60% of the page's height spans the whole range. Main thread.
 */
class EdgeBrightness(private val app: App, private val root: FrameLayout) {
    private var level = 0.5f
    private var active = false
    private val hint by lazy { BrightnessHint(app, root) }

    fun start() {
        active = true
        level = app.settings.brightness?.toFloat() ?: (app.platform.system as? AndroidSystem)?.brightnessNow() ?: 0.5f
        show()
    }

    fun slide(dy: Float, pageHeight: Int) {
        if (!active) return
        level = (level - dy / (pageHeight * 0.6f).coerceAtLeast(1f)).coerceIn(0.01f, 1f)
        app.platform.system.setBrightness(level)
        show()
    }

    fun end() {
        if (!active) return
        active = false
        val kept = level.toDouble()
        app.saveSettings(app.settings.copy(brightness = kept, brightnessHand = kept))
        hint.later()
    }

    private fun show() = hint.show(Math.round(level * 100))
}
