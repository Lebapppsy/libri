package libri.core.platform

/** One audio file of an audiobook, in playing order. */
class AudioItem(val uri: String, val title: String)

/** A chapter mark inside a single-file audiobook (M4B). */
class ChapterMark(val title: String, val startMs: Long)

class OpenRequest(
    val id: String,
    val title: String,
    val author: String,
    val items: List<AudioItem>,
    /** Chapter marks for a single-file audiobook; empty for a list of files. */
    val chapters: List<ChapterMark>,
    val startIndex: Int,
    val startMs: Long,
    val speed: Float,
    /** The reader chose the place before loading: it starts there, with no step back for the earlier pause. */
    val chosen: Boolean = false,
)

class PlayerState(
    val id: String?,
    val playing: Boolean,
    /** The file playing, from 0. */
    val index: Int,
    val count: Int,
    val positionMs: Long,
    /** Length of the current file, or -1 while unknown. */
    val durationMs: Long,
    val speed: Float,
    /** Sleep-timer time left, or -1 when none runs. */
    val sleepMs: Long,
    val sleepEndOfChapter: Boolean,
    val ended: Boolean,
    val buffering: Boolean,
)

/** Time heard on a day ("2026-11-21") in an hour (0 to 23), of an audiobook. */
class HeardTime(val day: String, val hour: Int, val id: String, val ms: Long)

class SavedPosition(val index: Int, val positionMs: Long, val speed: Float)

/**
 * The audiobook player, in a service of its own so it plays with the screen off. The sleep timer, remembered positions
 * and time heard live there too, as the screens may be gone while audio plays.
 */
interface Audio {
    fun open(request: OpenRequest): PlayerState
    fun play(): PlayerState
    fun pause(): PlayerState

    /** In the current file, or in file `index` when 0 or more. */
    fun seek(positionMs: Long, index: Int = -1): PlayerState

    /** A relative seek. `previousMs`: the previous file's length, for a skip back across this file's start. */
    fun skip(deltaMs: Long, previousMs: Long = -1): PlayerState

    /** The time heard since the last call. */
    fun takeHeard(): List<HeardTime>
    fun setSpeed(rate: Float): PlayerState

    /** `minutes` above 0, or `endOfChapter`, or neither to clear the timer. */
    fun setSleepTimer(minutes: Int, endOfChapter: Boolean): PlayerState

    fun savedPosition(audiobookId: String): SavedPosition?

    /**
     * A speed for an audiobook the player does not hold now, kept with its remembered place; nothing when it remembers
     * none (the record's speed is used then).
     */
    fun rememberSpeed(audiobookId: String, speed: Float)

    /** Forgets the audiobook's place and pause, so the same files added again start afresh. */
    fun forget(audiobookId: String)
    fun state(): PlayerState
    fun stop(): PlayerState

    /** Updates twice a second, on the main thread; returns the way to stop listening. */
    fun onState(listener: (PlayerState) -> Unit): () -> Unit
}
