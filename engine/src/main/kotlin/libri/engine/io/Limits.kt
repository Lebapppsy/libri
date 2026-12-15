package libri.engine.io

import libri.engine.layout.LayoutStopped

/** The most the engine will read on a file's say-so: every count and length from a book is checked against these. */
object Limits {
    const val ZIP_ENTRIES = 20_000

    /** The most one zip entry may hold, counted while inflating: the zip-bomb guard, well under the app's memory. */
    const val ENTRY_BYTES = 64L * 1024 * 1024

    /** The most a chapter's text (or a package file) may hold inflated. */
    const val TEXT_ENTRY_BYTES = 16 * 1024 * 1024

    /** The most a MOBI's text may unpack to: the whole book's text in one stream. */
    const val MOBI_TEXT_BYTES = 64 * 1024 * 1024
    const val CONTENTS_DEPTH = 32

    /** How deep elements may stand in a chapter's tree, so walks that recurse per level cannot overflow a stack. */
    const val NESTING = 256

    /** The most an FB2 may be: opening one costs the file once plus its text three times over. */
    const val FB2_BYTES = 64 * 1024 * 1024

    /** The most an FB2 in UTF-16 may be: it is held some five times over while it opens. */
    const val FB2_WIDE_BYTES = 32 * 1024 * 1024
}

/** Why a book could not be opened, in the kinds the reader is told about (see docs/ENGINE.md, "Refused"). */
class BookError(val kind: Kind, detail: String) : Exception(detail) {
    /** Empty: read, but nothing in it to show (a comic with no pictures). */
    enum class Kind { Protected, Unsupported, Locked, Damaged, TooLarge, Empty }

    companion object {
        /**
         * What a fault met while reading a book comes to: Damaged, with the fault as its cause; null for what no book is to
         * blame for, which must go on up (out of memory, a layout no longer wanted).
         */
        fun from(e: Throwable): BookError? = when (e) {
            is BookError -> e
            is LayoutStopped -> if (e.tooLong) BookError(Kind.Damaged, e.toString()).also { it.initCause(e) } else null
            is Exception -> BookError(Kind.Damaged, e.toString()).also { it.initCause(e) }
            is StackOverflowError -> BookError(Kind.Damaged, "the book nests too deeply").also { it.initCause(e) }
            else -> null
        }
    }
}
