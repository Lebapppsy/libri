package libri.app.shell

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import libri.app.kit.Tokens
import libri.core.platform.ScreenMode
import libri.core.platform.fastestRate

/**
 * Asks for the display's fastest rate (120 or 144 a second) while the reader touches or turns, and lets it go
 * [LET_GO_MS] after: a page being read stands still, and the display may then rest as low as it likes. Without asking,
 * some phones keep an app they do not know at 60. Nothing is asked with E-ink on or the battery saver on. The rate alone
 * is asked, never a display mode, so a foldable opened meanwhile is not held to the other screen's. Main thread.
 */
internal class ScreenRate(private val activity: Activity) {
    private val later = Handler(Looper.getMainLooper())
    private val letGo = Runnable { set(0f) }
    private var asked = 0f

    /** A touch or a key: fast now, and let go in a while unless a finger stays down ([held]). */
    fun used() {
        if (asked == 0f && !Tokens.still && !savingPower()) fastest()?.let(::set)
        released()
    }

    /** A finger is down: the rate stays until it lifts. */
    fun held() = later.removeCallbacks(letGo)

    fun released() {
        later.removeCallbacks(letGo)
        if (asked != 0f) later.postDelayed(letGo, LET_GO_MS)
    }

    /** The window goes: nothing is left waiting to touch it. */
    fun close() = later.removeCallbacks(letGo)

    private fun fastest(): Float? {
        val display = activity.display ?: return null
        val now = display.mode
        return fastestRate(display.supportedModes.map { ScreenMode(it.physicalWidth, it.physicalHeight, it.refreshRate) }, now.physicalWidth, now.physicalHeight)
    }

    private fun savingPower() = activity.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

    private fun set(rate: Float) {
        if (rate == asked) return
        asked = rate
        activity.window.attributes = activity.window.attributes.apply { preferredRefreshRate = rate }
    }

    private companion object {
        /** Longer than a fling or a page turn, and than the pause between pages leafed through. */
        const val LET_GO_MS = 3000L
    }
}
