package libri.core.audio

/** What the player does with a landing from the paired book: a place in its audiobook, played or left as it was. */
enum class Arrive {
    /** The player has not said what it holds yet: the place is kept until it has. */
    WAIT,
    SEEK,
    /** Another book plays and this one is not to play: the place shown moves, the other plays on, and Play starts there. */
    SHOW,
    LOAD,
}

/** The landing's choice, and whether the player starts once it is made. */
data class Arrival(val how: Arrive, val start: Boolean)

/**
 * The landing's choice from what the player holds. `decided`: it has said what it holds; `other`: another book plays;
 * `play`: the landing plays (Listen from here) rather than leaving the sound as it was. With `play` false nothing
 * starts or stops.
 */
fun arrival(decided: Boolean, loaded: Boolean, playing: Boolean, other: Boolean, play: Boolean): Arrival = when {
    !decided -> Arrival(Arrive.WAIT, false)
    loaded -> Arrival(Arrive.SEEK, play && !playing)
    other && !play -> Arrival(Arrive.SHOW, false)
    else -> Arrival(Arrive.LOAD, play)
}
