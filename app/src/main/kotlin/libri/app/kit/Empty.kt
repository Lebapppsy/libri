package libri.app.kit

import android.content.Context
import android.view.Gravity

/** Where a line that says there is nothing here stands, which sets its size. */
enum class EmptyPlace {
    /** A whole screen's: a shelf with nothing to show, Reviews or the Stats tab with nothing yet. Centered. */
    SCREEN,
    /** A drawer's or a sheet's list: no bookmarks, nothing in the contents. */
    LIST,
    /** Inside a card or a sheet's part: no stars yet, nothing that day, no files match. */
    CARD,
}

/** A line that says there is nothing here, in gray, one size for each [EmptyPlace]. */
fun emptyLine(context: Context, place: EmptyPlace, words: String = ""): Label {
    val size = when (place) {
        EmptyPlace.SCREEN -> Tokens.BODY
        EmptyPlace.LIST -> Tokens.KEY_TEXT
        EmptyPlace.CARD -> Tokens.SMALL
    }
    return Label(context, size, muted = true).apply {
        text = words
        if (place == EmptyPlace.SCREEN) gravity = Gravity.CENTER
    }
}
