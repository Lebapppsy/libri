package libri.core.audio

/**
 * When the player's next tick is wanted: only while playing or a sleep timer runs, so no wake-ups while paused. Times
 * are ms of one clock, passed in.
 */
object PlayerTick {
    const val FADE_TICK_MS = 250L
    /** The tick for the place and the time heard (counted from the clock, so nothing is lost between ticks). */
    const val SLOW_TICK_MS = 30_000L
    /** A sleep timer's fade-out: its last ten seconds. */
    const val FADE_MS = 10_000L

    /** Milliseconds from `now` to the next tick, or null for none. `sleepDeadline` is 0 with no sleep timer. */
    fun nextMs(playing: Boolean, sleepDeadline: Long, now: Long): Long? {
        val timer = sleepDeadline > 0L
        if (!playing && !timer) return null
        if (!timer) return SLOW_TICK_MS
        val left = sleepDeadline - now
        // Paused: nothing to fade, so one tick at the deadline ends the timer.
        if (!playing) return left.coerceAtLeast(20L)
        return if (left <= FADE_MS) FADE_TICK_MS else minOf(SLOW_TICK_MS, left - FADE_MS).coerceAtLeast(20L)
    }
}
