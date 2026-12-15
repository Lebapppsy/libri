package libri.core

import libri.core.dict.parseWiktionary
import libri.core.library.importLibrary
import libri.core.library.parseBook
import libri.core.platform.MemoryStorage
import libri.core.reader.parseBookmark
import libri.core.reader.parseHighlight
import libri.core.reader.parsePosition
import libri.core.util.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.floor
import kotlin.math.pow

/*
 * test/fuzz.test.ts ("freaky saved data"), with the readers of saved data ported so far: each joins PARSERS as it is
 * ported. The settings case waits for Settings.kt.
 */

/** A small seeded random source, so a failure can be repeated (the old test's, number for number). */
private fun random(seed: Int): () -> Double {
    var s = seed
    return {
        s = (s xor (s ushr 15)) * 0x2c1b3c6d + 0x9e3779b9.toInt()
        s = s xor (s ushr 13)
        (s.toLong() and 0xffffffffL) / 4294967296.0
    }
}

/** Keys the app's records really use, so the junk reaches the code that reads them. */
private val KEYS = listOf(
    "id", "title", "author", "progress", "opened", "added", "cfi", "fraction", "color", "text", "theme", "themes", "paper", "ink",
    "paperStrength", "inkStrength", "bg", "fg", "font", "fontSize", "days", "read", "listen", "pages", "tracks", "resume", "marks",
    "durationMs", "positionMs", "index", "ms", "at", "look", "dayTheme", "nightTheme", "statusFont", "stores", "kind", "file", "source",
    "__proto__", "constructor", "toString", "length",
)

private val NUMBERS = listOf(0.0, -1.0, 1.0, 0.5, 1e308, -1e308, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 2.0.pow(53), -0.0)
private val TEXTS = listOf("", " ", "none", "dusk", "press", "carbon", "#zzz", "#fff", "red", "<script>", "\u0000", "é".repeat(5000), "2026-02-30", "custom:", "custom:x")

/** Any value a damaged database or a hand-edited file might hold (JavaScript's undefined is null here). */
private fun junk(next: () -> Double, depth: Int = 0): Any? {
    fun <T> pick(list: List<T>): T = list[floor(next() * list.size).toInt()]
    return when (floor(next() * (if (depth > 3) 7 else 10)).toInt()) {
        0, 1 -> null
        2 -> pick(NUMBERS)
        3 -> pick(TEXTS)
        4 -> pick(listOf(true, false))
        5 -> "Symbol(Symbol.iterator)"
        6 -> floor(next() * 1000).toLong().toString()
        7 -> List(floor(next() * 6).toInt()) { junk(next, depth + 1) }
        else -> {
            val out = LinkedHashMap<String, Any?>()
            var i = floor(next() * 8).toInt()
            while (i > 0) {
                out[pick(KEYS)] = junk(next, depth + 1)
                i--
            }
            out
        }
    }
}

private val PARSERS: List<Pair<String, (Any?) -> Any?>> = listOf(
    "parseBook" to { v -> parseBook(v) },
    "parseBookmark" to { v -> parseBookmark(v) },
    "parseHighlight" to { v -> parseHighlight(v) },
    "parsePosition" to { v -> parsePosition(v) },
    "parseWiktionary" to { v -> parseWiktionary(v) },
)

class FuzzTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun neverThrowsOnAnyOf3000RandomValuesForEveryReaderOfSavedData() {
        val next = random(20261118)
        repeat(3000) {
            val value = junk(next)
            for ((name, parse) in PARSERS) {
                try {
                    parse(value)
                } catch (error: Exception) {
                    throw AssertionError("$name threw on ${Json.write(value).take(200)}: $error", error)
                }
            }
        }
    }

    @Test fun turnsAwayJunkLibraryFilesWithAPlainMessageAndChangesNothing() {
        val storage = MemoryStorage()
        val files = FakeLibraryFiles(tmp.newFolder())
        storage.put("settings", "reader", mapOf("theme" to "sepia"))
        val texts = listOf("", "not json", "{}", "[]", "null", "{\"kind\":\"libri-library\"}", "{\"kind\":\"libri-library\",\"stores\":5}", Json.write(mapOf("kind" to "other", "stores" to emptyMap<String, Any?>())))
        for (text in texts) {
            try {
                importLibrary(storage, files, text.toByteArray())
                fail("taken: $text")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("not a Libri library file"))
            }
        }
        // A real kind with junk inside: only well-formed entries come in, and nothing throws.
        val next = random(3)
        val stores = mapOf("settings" to listOf(junk(next), listOf("ok", mapOf("a" to 1)), "x", listOf(5, "y")), "library" to junk(next))
        importLibrary(storage, files, Json.write(mapOf("kind" to "libri-library", "version" to 1, "stores" to stores)).toByteArray())
        assertEquals(mapOf("theme" to "sepia"), storage.get("settings", "reader"))
    }
}
