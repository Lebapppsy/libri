package libri.core.audio

import libri.core.model.AudiobookRecord
import libri.core.model.ReadingPosition
import libri.core.platform.PlayerState
import libri.core.platform.SavedPosition
import libri.engine.place.Place

/**
 * Where the paired audiobook is, for Go to where you listened (row and jump both ask here, so a row never promises a
 * place its jump lacks): the player's place when it holds this book, else where it would open; none for a book set to
 * start over or with no place kept.
 */
fun heardPlace(book: AudiobookRecord, live: PlayerState?, saved: SavedPosition?): SavedPosition? {
    if (live != null && live.id == book.id && live.count > 0) return SavedPosition(live.index, live.positionMs, live.speed)
    if (book.startOver) return null
    if (saved == null && book.resumeIndex < 0) return null
    return startOf(book, saved)
}

/** Where the paired book is read, for Go to where you read. */
sealed class ReadFrom {
    /** The first sentence of the page an open reader of the book shows. */
    class Page(val place: Place) : ReadFrom()
    /** The saved position, a CFI. */
    class Saved(val cfi: String) : ReadFrom()
}

/** The page a reader on the screens shows (`shown`), else the saved position; none for a book never opened. */
fun readFrom(shown: Place?, saved: ReadingPosition?): ReadFrom? = when {
    shown != null -> ReadFrom.Page(shown)
    saved != null -> ReadFrom.Saved(saved.cfi)
    else -> null
}
