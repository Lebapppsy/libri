package libri.engine

import libri.engine.render.DisplayList
import org.junit.Assert.assertEquals
import java.io.File

/**
 * A page's display list written out as text, so a change in layout shows as a diff a person can read: one line per row
 * (its baseline, then each run's face, size and color, then its words, each at its x), then each picture and rule with
 * its box. Kept beside a test with [expect].
 *
 * Words are found from the gaps: with [FakeText] a letter is half an em wide, so a glyph further on than that starts a
 * new word. A glyph off its row's baseline (a superscript) is written with its offset, `"2"^-5.3`.
 */
object PageText {
    fun of(list: DisplayList, faceName: (Int) -> String = { "face$it" }, advance: (id: Int, size: Float) -> Float = { _, size -> size * 0.5f }): String {
        val out = StringBuilder()
        // Every glyph with its run: face, size, color.
        val runOf = IntArray(list.glyphCount)
        for (r in 0 until list.runCount) for (g in list.runStart[r] until list.runStart[r] + list.runLength[r]) runOf[g] = r
        var g = 0
        while (g < list.glyphCount) {
            // A row: glyphs in order while each stays within 0.6 em of the row's first; its baseline the most common y.
            val first = g
            val y0 = list.glyphPositions[g * 2 + 1]
            while (g < list.glyphCount && Math.abs(list.glyphPositions[g * 2 + 1] - y0) < 0.6f * list.runSize[runOf[g]]) g++
            val ys = (first until g).map { list.glyphPositions[it * 2 + 1] }
            val base = ys.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
            out.append(n(base)).append(':')
            var lastRun = -1
            var k = first
            while (k < g) {
                val r = runOf[k]
                if (r != lastRun) {
                    out.append(" [").append(faceName(list.runFace[r])).append(' ').append(n(list.runSize[r]))
                    if (list.runColor[r] != 0) out.append(" #").append(String.format("%08X", list.runColor[r]))
                    out.append(']')
                    lastRun = r
                }
                // A word: glyphs of one run, one offset, each where the last one's advance ends.
                val x = list.glyphPositions[k * 2]
                val dy = list.glyphPositions[k * 2 + 1] - base
                val word = StringBuilder()
                var end = k
                var nextX = x
                while (end < g && runOf[end] == r && list.glyphPositions[end * 2 + 1] - base == dy &&
                    (end == k || Math.abs(list.glyphPositions[end * 2] - nextX) < 0.05f * list.runSize[r])) {
                    word.appendCodePoint(list.glyphIds[end])
                    nextX = list.glyphPositions[end * 2] + advance(list.glyphIds[end], list.runSize[r])
                    end++
                }
                out.append(' ').append(n(x)).append(":\"").append(word).append('"')
                if (dy != 0f) out.append('^').append(n(dy))
                k = end
            }
            out.append('\n')
        }
        for (p in 0 until list.pictureCount) {
            out.append("picture ").append(list.pictureNode[p]).append(": ").append(box(list.pictureRect, p)).append('\n')
        }
        for (r in 0 until list.ruleCount) {
            out.append("rule: ").append(box(list.ruleRect, r))
            if (list.ruleColor[r] != 0) out.append(" #").append(String.format("%08X", list.ruleColor[r]))
            out.append('\n')
        }
        return out.toString()
    }

    /**
     * Checks `actual` against the text kept in `engine/src/test/pages/<name>.txt`. Run with LIBRI_PAGES=write to write
     * it instead (a new page, or a change in layout meant to happen); the diff then shows what moved.
     */
    fun expect(name: String, actual: String) {
        val dir = listOf(File("engine/src/test/pages"), File("src/test/pages")).firstOrNull { it.isDirectory }
            ?: File(if (File("engine").isDirectory) "engine/src/test/pages" else "src/test/pages").also { it.mkdirs() }
        val file = File(dir, "$name.txt")
        if (System.getenv("LIBRI_PAGES") == "write" || !file.exists()) {
            file.writeText(actual)
            return
        }
        assertEquals("the page $name as text (LIBRI_PAGES=write keeps the new one)", file.readText().replace("\r\n", "\n"), actual)
    }

    private fun box(a: FloatArray, i: Int) = "${n(a[i * 4])},${n(a[i * 4 + 1])} to ${n(a[i * 4 + 2])},${n(a[i * 4 + 3])}"

    /** A number to a tenth, without a trailing ".0". */
    private fun n(v: Float): String {
        val t = Math.round(v * 10f) / 10f
        return if (t == Math.round(t).toFloat()) Math.round(t).toString() else t.toString()
    }
}
