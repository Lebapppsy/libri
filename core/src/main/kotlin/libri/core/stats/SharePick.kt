package libri.core.stats

/*
 * Picking books to share on the Reviews page. Everything shown starts picked; only the keys left out by hand are
 * remembered, so the period, filter and search narrow the pick, and a hidden book comes back picked when they clear.
 */

object TickState {
    const val ALL = "all"
    const val SOME = "some"
    const val NONE = "none"
}

fun pickedOf(shown: List<FinishedItem>, leftOut: Set<String>): List<FinishedItem> = shown.filter { it.key !in leftOut }

fun togglePick(leftOut: Set<String>, key: String): Set<String> {
    val next = LinkedHashSet(leftOut)
    if (!next.remove(key)) next.add(key)
    return next
}

/** A heading's tick (a month's, or the whole page's), a TickState. */
fun tickState(keys: List<String>, leftOut: Set<String>): String {
    val leftOutCount = keys.count { it in leftOut }
    return if (leftOutCount == 0) TickState.ALL else if (leftOutCount == keys.size) TickState.NONE else TickState.SOME
}

/** All picked: leaves them all out; otherwise picks them all. */
fun toggleGroup(leftOut: Set<String>, keys: List<String>): Set<String> = setPicked(leftOut, keys, tickState(keys, leftOut) != TickState.ALL)

/** For the books shown now; the others keep their state. */
fun setPicked(leftOut: Set<String>, keys: List<String>, picked: Boolean): Set<String> {
    val next = LinkedHashSet(leftOut)
    for (key in keys) if (picked) next.remove(key) else next.add(key)
    return next
}

/** "17 of 19 picked". */
fun pickLine(shown: Int, picked: Int): String = "$picked of $shown picked"
