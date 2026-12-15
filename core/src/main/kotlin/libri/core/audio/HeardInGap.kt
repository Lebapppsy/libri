package libri.core.audio

/**
 * The time heard (ms) in the `gapMs` since the player last counted. Up to two minutes is a tick's gap and counts whole;
 * a longer one means the thread slept, so it counts the place moved (`playedMs`) at `speed`, clamped to the gap. Not
 * measurable across files, and nothing when not playing.
 */
fun heardInGap(gapMs: Long, playing: Boolean, sameFile: Boolean, playedMs: Long, speed: Float): Long = when {
    gapMs <= 120_000 -> gapMs
    playing && sameFile -> (playedMs / speed.coerceAtLeast(0.1f)).toLong().coerceIn(0L, gapMs)
    else -> 0L
}
