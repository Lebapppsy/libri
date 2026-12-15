package libri.core.util

/*
 * Wrapping rule 4 (ARCHITECTURE.md): a number never breaks from its unit, nor a date or a time ("2.5 MB", "Nov 19",
 * "1 h 20 min"); the space between becomes a no-break space. Digits are [0-9], not \d, which takes other scripts' too.
 */

private const val NBSP = ' '

private val UNITS = listOf(
    "KB", "MB", "GB", "kB", "h", "min", "mins", "s", "ms", "×",
    "pages?", "books?", "audiobooks?", "fonts?", "styles?", "chapters?", "words?", "stars?", "records?", "files?", "folders?",
    "highlights?", "bookmarks?", "notes?", "reviews?", "times", "more",
    "hours?", "minutes?", "seconds?", "days?", "weeks?", "months?", "years?",
).joinToString("|")
private const val MONTHS = "Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec|January|February|March|April|June|July|August|September|October|November|December"

/** "2.5 MB", "19 Nov": a number, a space, a unit or a month, and no letter straight after it. */
private val NUMBER_UNIT = Regex("([0-9]) (?=(?:$UNITS|$MONTHS)(?![\\p{L}0-9]))")
private val MONTH_NUMBER = Regex("(?<![\\p{L}])($MONTHS) (?=[0-9])")
private val HOURS_MINUTES = Regex("([0-9] h) (?=[0-9])")

fun keepTogether(text: String): String {
    if (text.none { it in '0'..'9' }) return text
    return text.replace(NUMBER_UNIT, "$1$NBSP").replace(MONTH_NUMBER, "$1$NBSP").replace(HOURS_MINUTES, "$1$NBSP")
}
