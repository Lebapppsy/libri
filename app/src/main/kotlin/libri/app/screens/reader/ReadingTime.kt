package libri.app.screens.reader

import android.app.Activity
import android.app.Application
import android.os.Bundle
import libri.app.shell.App

/**
 * The time a book is read, for Stats: counted while the book is the screen on top and the app in front; a small step
 * forward counts as a page read, anything else only as time. Main thread.
 */
internal class ReadingTime(private val app: App, private val bookId: String) {
    private var lastFraction = Double.NaN
    private var opened = false
    private var onTop = false
    private var inFront = true
    private var counting = false
    private var closed = false

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) { inFront = true; resume() }
        override fun onActivityPaused(activity: Activity) { inFront = false; pause() }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    init {
        app.registerActivityLifecycleCallbacks(lifecycle)
    }

    /** A page shown at `fraction` of the book; `moved`: not the page before; `pages`: the book's pages when known. */
    fun page(fraction: Double, moved: Boolean, pages: Int = 0) {
        if (closed) return
        if (!opened) {
            opened = true
            lastFraction = fraction
            resume()
            return
        }
        val step = fraction - lastFraction
        if (moved) lastFraction = fraction
        if (!counting) return
        // A step forward under 5% of the book is a turn, a longer one a jump; in a book of few pages one page counts too.
        val turn = if (pages > 0) maxOf(0.05, 1.5 / pages) else 0.05
        if (moved && step > 0 && step < turn) app.stats.pageTurned() else app.stats.readingActivity()
    }

    /** A tap on the page or the bars. */
    fun activity() {
        if (counting) app.stats.readingActivity()
    }

    fun shown() {
        onTop = true
        resume()
    }

    fun hidden() {
        onTop = false
        pause()
    }

    fun closed() {
        if (closed) return
        pause()
        closed = true
        app.unregisterActivityLifecycleCallbacks(lifecycle)
    }

    private fun resume() {
        if (closed || !opened || !onTop || !inFront || counting) return
        counting = true
        app.stats.readingResumed(bookId)
    }

    private fun pause() {
        if (!counting) return
        counting = false
        app.stats.readingPaused()
    }
}
