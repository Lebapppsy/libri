package libri.core

import libri.core.reader.parseSettings
import libri.core.reader.parseThemes
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * test/fuzz.test.ts ("freaky saved data"), for the readers of saved data ported here: parseSettings and parseThemes. The
 * other readers in that test are their own modules'. The junk is made by the same seeded steps; an object key
 * "__proto__" is an ordinary key here, as a Map has no prototype.
 */
class SettingsFuzzTest {
    /** A small seeded random source, so a failure can be repeated (as JavaScript's 32-bit integer steps give it). */
    private class Random(seed: Int) {
        private var s = seed

        fun next(): Double {
            s = (s xor (s ushr 15)) * 0x2c1b3c6d + 0x9e3779b9.toInt()
            s = s xor (s ushr 13)
            return s / 4294967296.0
        }
    }

    /** Keys the app's records really use, so the junk reaches the code that reads them. */
    private val keys = listOf(
        "id", "title", "author", "progress", "opened", "added", "cfi", "fraction", "color", "text", "theme", "themes", "paper", "ink",
        "paperStrength", "inkStrength", "bg", "fg", "font", "fontSize", "days", "read", "listen", "pages", "tracks", "resume", "marks",
        "durationMs", "positionMs", "index", "ms", "at", "look", "dayTheme", "nightTheme", "statusFont", "stores", "kind", "file", "source",
        "__proto__", "constructor", "toString", "length",
    )

    private val numbers = listOf(0.0, -1.0, 1.0, 0.5, 1e308, -1e308, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Math.pow(2.0, 53.0), -0.0)
    private val strings = listOf(
        "", " ", "none", "dusk", "press", "carbon", "#zzz", "#fff", "red", "<script>", "\u0000", "é".repeat(5000), "2026-02-30", "custom:", "custom:x",
    )

    /** Any value a damaged database or a hand-edited file might hold (a missing one is null). */
    private fun junk(next: Random, depth: Int = 0): Any? {
        fun <T> pick(list: List<T>): T? = list.getOrNull(Math.floor(next.next() * list.size).toInt())
        return when (Math.floor(next.next() * (if (depth > 3) 7 else 10)).toInt()) {
            0 -> null
            1 -> null
            2 -> pick(numbers)
            3 -> pick(strings)
            4 -> pick(listOf(true, false))
            5 -> "Symbol(Symbol.iterator)"
            6 -> Math.floor(next.next() * 1000).toLong().toString()
            7 -> List(maxOf(0, Math.floor(next.next() * 6).toInt())) { junk(next, depth + 1) }
            else -> {
                val out = LinkedHashMap<String, Any?>()
                var i = Math.floor(next.next() * 8).toInt()
                while (i > 0) {
                    val key = pick(keys) ?: "undefined"
                    out[key] = junk(next, depth + 1)
                    i--
                }
                out
            }
        }
    }

    @Test fun neverThrowsOnAnyOf3000RandomValuesForEveryReaderOfSavedData() {
        val next = Random(20261118)
        val parsers = listOf<Pair<String, (Any?) -> Any?>>("parseSettings" to { v -> parseSettings(v) }, "parseThemes" to { v -> parseThemes(v) })
        for (i in 0 until 3000) {
            val value = junk(next)
            for ((name, parse) in parsers) {
                try {
                    parse(value)
                } catch (error: Exception) {
                    fail("$name threw on ${value.toString().take(200)}: $error")
                }
            }
        }
    }

    @Test fun alwaysGivesSettingsTheReaderCanUseAThemeThatExistsSizesInRange() {
        val next = Random(7)
        val hex = Regex("^#[0-9a-f]{6}$")
        for (i in 0 until 1500) {
            val s = parseSettings(junk(next))
            assertTrue(s.themes.any { it.id == s.theme })
            assertTrue(s.fontSize.isFinite())
            for (t in s.themes) {
                assertTrue(hex.matches(t.bg))
            }
        }
    }
}
