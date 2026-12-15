package libri.core.audio

/*
 * Stepping through a one-file audiobook's chapter marks: `starts` are the chapters' start times (ms), rising.
 */

/** The first chapter start more than a quarter second past `positionMs` (a place at a mark is in that chapter); null after the last. */
fun nextChapterStart(starts: LongArray, positionMs: Long): Long? = starts.firstOrNull { it > positionMs + 250 }

/**
 * Where a chapter back (`direction` below 0) or on goes: back to this chapter's start, or the previous one's when under
 * three seconds in; on to the next start, null in the last chapter.
 */
fun chapterStepTo(starts: LongArray, positionMs: Long, direction: Int): Long? =
    if (direction < 0) {
        val current = starts.lastOrNull { it <= positionMs } ?: 0L
        if (positionMs - current > 3000) current else starts.lastOrNull { it < current } ?: 0L
    } else {
        nextChapterStart(starts, positionMs)
    }
