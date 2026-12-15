package libri.app.page

import android.os.SystemClock

/**
 * How long a page new on screen holds its text back waiting for its ink (PageInking), set from recent ink times in the
 * look in use; quick turning holds none. Main thread.
 */
internal class InkHold(private val view: PageView) {
    /** Uptime ms until which the shown page's text waits for its ink before it is shown clean. */
    private var until = 0L
    private val over = Runnable { view.slots[1].recorded = false; view.invalidate() }
    private var lastArrival = 0L
    /** The shown page's last ink times (ms, asked to come) and the look they were in. */
    private val times = LongArray(9)
    private var known = 0
    private var look = Int.MIN_VALUE

    /** A page came on screen: whether it came within `quick` ms of the one before. */
    fun arrivedQuickly(quick: Long): Boolean {
        val now = SystemClock.uptimeMillis()
        val was = now - lastArrival < quick
        lastArrival = now
        return was
    }

    fun start(ms: Long) {
        until = SystemClock.uptimeMillis() + ms
        view.removeCallbacks(over)
        view.postDelayed(over, ms)
    }

    fun cancel() {
        until = 0L
        view.removeCallbacks(over)
    }

    val running: Boolean get() = SystemClock.uptimeMillis() < until

    /** The hold in look `lookNow`: recent ink times' median * 5/4 + 8 ms, capped at `most` (`most` until three are known). */
    fun ms(lookNow: Int, most: Long): Long {
        if (look != lookNow || known < 3) return most
        val n = minOf(known, times.size)
        val sorted = times.copyOf(n).also { it.sort() }
        return minOf(most, sorted[n / 2] * 5 / 4 + 8)
    }

    /** A new look starts the count again. */
    fun noteInkTime(lookNow: Int, ms: Long) {
        if (look != lookNow) { look = lookNow; known = 0 }
        times[known % times.size] = ms
        known++
    }
}
