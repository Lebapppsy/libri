package libri.core.util

/*
 * JavaScript's white space (its `\s` and `trim()`), for ported code that must treat text the same way: Java's `\s` is
 * ASCII only, and Kotlin's trim() leaves U+FEFF but takes U+001C to U+001F.
 */

/** JavaScript's `\s`, as a character class for a Regex. */
internal const val JS_SPACE = "[\\t\\n\\u000b\\f\\r \\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]"

private const val JS_SPACES = "\t\n\u000b\u000c\r                  　﻿"

internal fun isJsSpace(c: Char): Boolean = JS_SPACES.indexOf(c) >= 0

/** JavaScript's `String.prototype.trim`. */
internal fun jsTrim(text: String): String = text.trim(::isJsSpace)
