package libri.core.reader

import kotlin.math.max

/**
 * The selection popup in px from the screen's top-left: the keys' bar over the words, the dictionary card under them,
 * each centered on the words. With room neither way the card takes the larger side and [short] is what it must give up.
 */
class PopupPlace(val barX: Float, val barY: Float, val cardX: Float, val cardY: Float, val short: Float)

/**
 * [over] and [under] are the lines the parts keep clear of (words, handles and gap); [ceiling] and [floor] the room
 * between the screen's bars; [cardH] 0 when the card is not by the words.
 */
fun popupPlace(
    wordsLeft: Float, wordsRight: Float, over: Float, under: Float,
    barW: Float, barH: Float, cardW: Float, cardH: Float,
    ceiling: Float, floor: Float, screenW: Float, edge: Float, gap: Float,
): PopupPlace {
    val middle = (wordsLeft + wordsRight) / 2
    fun across(width: Float) = (middle - width / 2f).coerceIn(edge, max(edge, screenW - width - edge))
    val barOver = over - barH >= ceiling
    val barY = if (barOver) over - barH else under
    val barAt = barY.coerceIn(ceiling, max(ceiling, floor - barH))
    // The card under the words (past the bar when the bar is under them too), else over them (past the bar when it is over).
    val belowTop = if (barOver) under else under + barH + gap
    val aboveEdge = if (barOver) barY - gap else over
    val roomBelow = floor - belowTop
    val roomAbove = aboveEdge - ceiling
    val cardY = when {
        cardH <= roomBelow -> belowTop
        cardH <= roomAbove -> aboveEdge - cardH
        roomBelow >= roomAbove -> belowTop
        else -> max(ceiling, aboveEdge - cardH)
    }.coerceIn(ceiling, max(ceiling, floor - cardH))
    val short = if (cardH <= roomBelow || cardH <= roomAbove) 0f else cardH - max(roomBelow, roomAbove)
    return PopupPlace(across(barW), barAt, across(cardW), cardY, short)
}
