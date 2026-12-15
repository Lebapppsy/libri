package libri.core.reader

/** The selection popup's row: copy, search and share, or the three highlight colors in their place. */
data class HighlightPick(
    /** The colors stand in the three buttons' place. */
    val colors: Boolean,
    /** An existing highlight's color (ringed, one of HIGHLIGHT_COLORS); null over words not highlighted. */
    val current: String?,
)

/** As the popup opens: the colors on an existing highlight, else the three buttons. */
fun openPick(current: String?): HighlightPick = HighlightPick(colors = current != null, current = current)

fun tapHighlight(pick: HighlightPick): HighlightPick = pick.copy(colors = !pick.colors)

/** A tap on a color: "add", "change" (to another color) or "remove" (its own color). */
fun tapColor(pick: HighlightPick, color: String): String {
    if (pick.current == null) return "add"
    return if (pick.current == color) "remove" else "change"
}
