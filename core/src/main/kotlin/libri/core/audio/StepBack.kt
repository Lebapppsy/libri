package libri.core.audio

/*
 * How far the player goes back when a book plays on after a break: the longer the break, the further back.
 */

/** Milliseconds back after another app spoke over the book for `awayMs`. */
fun interruptionRewindMs(awayMs: Long): Long = when {
    awayMs < 1_500 -> 0L
    awayMs < 20_000 -> 4_000L
    awayMs < 120_000 -> 8_000L
    else -> 15_000L
}

/** Milliseconds back after a pause by hand of `awayMs`. */
fun pauseRewindMs(awayMs: Long): Long = when {
    awayMs < 10_000 -> 0L
    awayMs < 60_000 -> 3_000L
    awayMs < 5 * 60_000 -> 8_000L
    awayMs < 30 * 60_000 -> 15_000L
    else -> 30_000L
}
