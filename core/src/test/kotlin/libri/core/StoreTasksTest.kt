package libri.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * A task handed to the database thread (`threads.store { … }`) whose whole body is one runCatching swallows a failed
 * save: Threads.store already catches what a task throws and tells it (storeFailed), so the reader hears of it. Read as
 * text from the app's sources, as UnusedCodeTest reads them.
 */
class StoreTasksTest {
    private val root: File = listOf(File("."), File("..")).first { File(it, "app/src/main").isDirectory }

    @Test fun noStoreTaskIsOneRunCatching() {
        val found = ArrayList<String>()
        File(root, "app/src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val text = f.readText()
            for (m in START.findAll(text)) {
                val open = m.range.last
                val end = closing(text, open)
                if (end < 0) continue
                var k = end + 1
                while (k < text.length && text[k].isWhitespace()) k++
                // The runCatching's block, then at once the store block's end: the whole body.
                if (k < text.length && text[k] == '}') found += "${f.relativeTo(root).invariantSeparatorsPath}:${text.substring(0, m.range.first).count { it == '\n' } + 1}"
            }
        }
        assertEquals("threads.store tasks that are one runCatching", emptyList<String>(), found)
    }

    /** The index of the brace that closes the one at `open`; -1 when it is not closed. Strings, chars and comments are skipped. */
    private fun closing(t: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < t.length) {
            when (t[i]) {
                '"' -> { i++; while (i < t.length && t[i] != '"') { if (t[i] == '\\') i++; i++ } }
                '\'' -> { i++; while (i < t.length && t[i] != '\'') { if (t[i] == '\\') i++; i++ } }
                '/' -> when (t.getOrNull(i + 1)) {
                    '/' -> while (i < t.length && t[i] != '\n') i++
                    '*' -> { i += 2; while (i + 1 < t.length && !(t[i] == '*' && t[i + 1] == '/')) i++; i++ }
                }
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return -1
    }

    private companion object {
        /** A store task's opening and a runCatching's, nothing but space between. */
        val START = Regex("""\.store\s*\{\s*runCatching\s*\{""")
    }
}
