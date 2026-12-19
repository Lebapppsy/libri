package libri.core.audio

import libri.core.util.JS_SPACE

/*
 * Chapter titles from an audiobook folder's file names. The patterns spell out their classes ([0-9], an explicit space
 * set, ASCII letters) so they match the same on every Java: the phone reads \d, \s and case more widely.
 */

private val EXTENSION = Regex("\\.(?=[a-zA-Z0-9]*[a-zA-Z])[a-zA-Z0-9]{1,5}\\z")
private val SPACES = Regex("$JS_SPACE+")
// Tried on text whose spaces are already single and plain.
private val NUMBERED = Regex("[0-9]+ *(?:[-–—:)]+|\\.(?![0-9])) *([\\s\\S]+)")
private val NUMBERED_BY_SPACE = Regex("[0-9]+ ([\\s\\S]+)")
private val DIGITS = Regex("[0-9]+")

/**
 * A chapter title from an audio file's name: "01 - The Beginning.mp3" gives "The Beginning", "Chapter_03.mp3" gives
 * "Chapter 03" and "03.mp3" gives "Track 3".
 */
fun chapterTitleFromFileName(fileName: String): String {
    val base = fileName.substring(maxOf(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1)
    val stem = base.replaceFirst(EXTENSION, "")
    val spaced = stem.replace('_', ' ').replace(SPACES, " ").trim()
    if (spaced.isEmpty()) return base.trim()

    val numbered = NUMBERED.matchEntire(spaced) ?: NUMBERED_BY_SPACE.matchEntire(spaced)
    val title = numbered?.groupValues?.get(1)?.trim() ?: spaced
    if (DIGITS.matches(title)) return "Track ${title.trimStart('0').ifEmpty { "0" }}"
    return title
}

