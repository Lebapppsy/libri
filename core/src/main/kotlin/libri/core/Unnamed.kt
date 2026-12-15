package libri.core

/**
 * A failure's message with every file name, path and file address cut to [CUT], for the problem report (a book's file
 * name is often its title). A type followed by a letter or a dot is no file's, so source files and a stack trace's
 * class names stay.
 */
object Unnamed {
    const val CUT = "<file>"

    private val ADDRESS = Regex("""\b(?:content|file)://[^\s"'<>()\[\]]+""")
    private val ABSOLUTE = Regex("""(?<![\w.])/(?:storage|sdcard|data|mnt|Android|Download|Documents|Music|Books|tmp)/[^\n:"'<>()\[\]]*""")
    private val TYPES = "epub|fb2|fbz|mobi|azw|azw3|kf8|pdf|cbz|cbr|cb7|zip|txt|html?|xhtml|m4b|m4a|mp3|mp4|aac|ogg|oga|opus|flac|wav|pcm|" +
        "jpe?g|png|gif|webp|svg|css|opf|ncx|dict|dz|ifo|idx|mdx|db|json"
    private val INSIDE = Regex("""(?<![\w.])[\w%\-.]+(?:/[\w%\-. ]+)+\.(?:$TYPES)(?![\w.])""", RegexOption.IGNORE_CASE)
    private val NAMED = Regex("""(?:^|(?<=[:"'(\[=]))[ \t]*[^\n:"'\[=<>]*?\.(?:$TYPES)(?![\w.])""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun of(text: String): String {
        var t = ADDRESS.replace(text, CUT)
        t = ABSOLUTE.replace(t, CUT)
        t = INSIDE.replace(t, CUT)
        t = NAMED.replace(t) { m -> (if (m.value.startsWith(" ") || m.value.startsWith("\t")) " " else "") + CUT }
        return t
    }
}
