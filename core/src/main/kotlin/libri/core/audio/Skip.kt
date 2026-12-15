package libri.core.audio

/*
 * Skips across the files of an audiobook by their lengths (-1 where not known): the player knows only the file playing,
 * so a long skip counted by it would stop at that file's end.
 */

/** Where a skip of `deltaMs` lands, clamped to the book; null when it needs a length that is not known. */
fun skipTarget(lengths: List<Long>, index: Int, positionMs: Long, deltaMs: Long): Pair<Int, Long>? {
    if (lengths.isEmpty() || index !in lengths.indices) return null
    var i = index
    var at = positionMs + deltaMs
    if (deltaMs >= 0) {
        while (true) {
            val length = lengths[i]
            if (length <= 0) return null
            if (at < length) return i to at
            if (i == lengths.size - 1) return i to length
            at -= length
            i++
        }
    }
    while (at < 0) {
        if (i == 0) return 0 to 0L
        i--
        val length = lengths[i]
        if (length <= 0) return null
        at += length
    }
    return i to at
}

/**
 * How far a held skip may count: to the book's end or start through the files of known length; without end ahead while
 * the file playing has no known length.
 */
fun skipRoom(lengths: List<Long>, index: Int, positionMs: Long, ahead: Boolean): Double {
    if (index !in lengths.indices) return if (ahead) Double.POSITIVE_INFINITY else positionMs.coerceAtLeast(0L).toDouble()
    if (!ahead) {
        var room = positionMs.coerceAtLeast(0L)
        var i = index - 1
        while (i >= 0 && lengths[i] > 0) room += lengths[i--]
        return room.toDouble()
    }
    if (lengths[index] <= 0) return Double.POSITIVE_INFINITY
    var room = (lengths[index] - positionMs).coerceAtLeast(0L)
    var i = index + 1
    while (i < lengths.size && lengths[i] > 0) room += lengths[i++]
    return room.toDouble()
}
