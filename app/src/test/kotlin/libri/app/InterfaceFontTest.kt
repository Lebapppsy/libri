package libri.app

import libri.app.kit.InterfaceFont
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/**
 * Literata made the interface's (kit/InterfaceFont), on the fonts the app ships: a well-formed font file with every
 * checksum right, the line heights asked for and no line gap, no MVAR, every digit of one width, every other character
 * on the glyph it had, and nothing else changed; a file it cannot read gives null.
 */
class InterfaceFontTest {
    /** A font file as read here, apart from the code under test: its table directory and its tables. */
    private class Sfnt(val bytes: ByteArray) {
        val b: ByteBuffer = ByteBuffer.wrap(bytes)
        /** Tag to (offset, length, checksum), in the directory's order. */
        val tables = LinkedHashMap<String, IntArray>()

        init {
            for (i in 0 until u16(4)) {
                val r = 12 + i * 16
                tables[String(bytes, r, 4, Charsets.ISO_8859_1)] = intArrayOf(b.getInt(r + 8), b.getInt(r + 12), b.getInt(r + 4))
            }
        }

        fun u16(at: Int): Int = b.getShort(at).toInt() and 0xFFFF
        fun s16(at: Int): Int = b.getShort(at).toInt()
        fun at(tag: String): Int = tables.getValue(tag)[0]
        fun table(tag: String): ByteArray = tables.getValue(tag).let { bytes.copyOfRange(it[0], it[0] + it[1]) }

        /** The Windows Unicode character map (format 4) as character to glyph, read by the spec. */
        fun charMap(): Map<Int, Int> {
            val c = at("cmap")
            val subtable = (0 until u16(c + 2)).map { c + 4 + it * 8 }.first { u16(it) == 3 && u16(it + 2) == 1 }
            val sub = c + b.getInt(subtable + 4)
            assertEquals("format", 4, u16(sub))
            val segments = u16(sub + 6) / 2
            val ends = sub + 14
            val starts = ends + segments * 2 + 2
            val deltas = starts + segments * 2
            val ranges = deltas + segments * 2
            assertEquals("the last segment ends at 0xFFFF", 0xFFFF, u16(ends + (segments - 1) * 2))
            val map = HashMap<Int, Int>()
            for (s in 0 until segments) {
                val start = u16(starts + s * 2)
                val end = u16(ends + s * 2)
                val delta = s16(deltas + s * 2)
                val range = u16(ranges + s * 2)
                if (s > 0) assertTrue("segments in order", start > u16(ends + (s - 1) * 2))
                for (ch in start..end) {
                    if (ch == 0xFFFF) continue
                    val g = if (range == 0) (ch + delta) and 0xFFFF
                    else u16(ranges + s * 2 + range + (ch - start) * 2).let { if (it == 0) 0 else (it + delta) and 0xFFFF }
                    if (g != 0) map[ch] = g
                }
            }
            return map
        }

        /** A glyph's advance at the font's default weight. */
        fun advance(glyph: Int): Int = u16(at("hmtx") + 4 * minOf(glyph, u16(at("hhea") + 34) - 1))
    }

    private fun asset(name: String): ByteArray =
        listOf("src/main/assets/fonts", "app/src/main/assets/fonts").map { File(it, name) }.first { it.isFile }.readBytes()

    private val shipped = listOf("Literata.ttf", "Literata-Italic.ttf")

    private fun made(name: String, ascent: Float = 0.928f, descent: Float = 0.244f): Pair<Sfnt, Sfnt> {
        val source = asset(name)
        val out = InterfaceFont.make(source, ascent, descent)
        assertNotNull(name, out)
        return Sfnt(source) to Sfnt(out!!)
    }

    /** The sum of big-endian 32-bit words, the last zero-padded, as a font's checksums are made. */
    private fun checksum(bytes: ByteArray): Int {
        var sum = 0
        for (i in bytes.indices step 4) {
            var word = 0
            for (k in 0 until 4) word = (word shl 8) or (if (i + k < bytes.size) bytes[i + k].toInt() and 0xFF else 0)
            sum += word
        }
        return sum
    }

    @Test fun theMadeFontIsWellFormedWithEveryChecksumRight() {
        for (name in shipped) {
            val (_, font) = made(name)
            val n = font.tables.size
            assertEquals(name, 0x00010000, font.b.getInt(0))
            var pow = 1
            while (pow * 2 <= n) pow *= 2
            assertEquals("$name searchRange", pow * 16, font.u16(6))
            assertEquals("$name entrySelector", Integer.numberOfTrailingZeros(pow), font.u16(8))
            assertEquals("$name rangeShift", n * 16 - pow * 16, font.u16(10))
            assertEquals("$name: tags in order", font.tables.keys.sorted(), font.tables.keys.toList())
            var end = 12 + n * 16
            for ((tag, t) in font.tables.entries.sortedBy { it.value[0] }) {
                assertEquals("$name $tag on a four-byte boundary", 0, t[0] % 4)
                assertTrue("$name $tag overlaps", t[0] >= end)
                end = t[0] + t[1]
                assertTrue("$name $tag past the end", end <= font.bytes.size)
                val data = font.table(tag)
                if (tag == "head") ByteBuffer.wrap(data).putInt(8, 0)
                assertEquals("$name $tag checksum", checksum(data), t[2])
            }
            assertEquals("$name whole file", 0xB1B0AFBA.toInt(), checksum(font.bytes))
        }
    }

    @Test fun theLineHeightsAreTheOnesAskedForWithNoGap() {
        for (name in shipped) {
            val (source, font) = made(name, 0.928f, 0.244f)
            val upem = source.u16(source.at("head") + 18)
            assertEquals(1000, upem)
            val hhea = font.at("hhea")
            assertEquals(928, font.s16(hhea + 4))
            assertEquals(-244, font.s16(hhea + 6))
            assertEquals(0, font.s16(hhea + 8))
            val os2 = font.at("OS/2")
            assertEquals(928, font.s16(os2 + 68))
            assertEquals(-244, font.s16(os2 + 70))
            assertEquals(0, font.s16(os2 + 72))
            assertEquals(928, font.u16(os2 + 74))
            assertEquals(244, font.u16(os2 + 76))
            // Rounded to the font's units.
            val (_, other) = made(name, 1.0566f, 0.2771f)
            assertEquals(1057, other.s16(other.at("hhea") + 4))
            assertEquals(-277, other.s16(other.at("hhea") + 6))
        }
    }

    @Test fun theVariableHeightsAreLeftOutAndNothingElseChanges() {
        val changedAt = mapOf("head" to (8 until 12), "hhea" to (4 until 10), "OS/2" to (68 until 78))
        for (name in shipped) {
            val (source, font) = made(name)
            assertTrue("$name has no MVAR to leave out", "MVAR" in source.tables)
            assertFalse(name, "MVAR" in font.tables)
            assertEquals(name, source.tables.keys - "MVAR", font.tables.keys)
            for (tag in font.tables.keys) {
                if (tag == "cmap") continue
                val before = source.table(tag)
                val after = font.table(tag)
                assertEquals("$name $tag length", before.size, after.size)
                val range = changedAt[tag]
                if (range == null) assertArrayEquals("$name $tag", before, after)
                else for (i in before.indices) if (i !in range) assertEquals("$name $tag byte $i", before[i], after[i])
            }
        }
    }

    @Test fun everyDigitIsOfOneWidthSoANumberDoesNotShiftAsItCounts() {
        for (name in shipped) {
            val (source, font) = made(name)
            val digits = ('0'..'9').map { it.code }
            val before = digits.map { source.advance(source.charMap().getValue(it)) }
            assertTrue("$name: its own digits are of one width already: $before", before.toSet().size > 1)
            val map = font.charMap()
            val after = digits.map { font.advance(map.getValue(it)) }
            assertEquals("$name: $after", 1, after.toSet().size)
        }
    }

    @Test fun everyOtherCharacterKeepsItsGlyph() {
        for (name in shipped) {
            val (source, font) = made(name)
            val before = source.charMap()
            val after = font.charMap()
            assertEquals(name, before.keys, after.keys)
            val digits = ('0'..'9').map { it.code }.toSet()
            val moved = before.keys.filter { it !in digits && before[it] != after[it] }
            assertTrue("$name: moved ${moved.take(10)}", moved.isEmpty())
            for (d in digits) assertNotEquals("$name digit ${d.toChar()}", before[d], after[d])
        }
    }

    @Test fun aFontWithNoTabularDigitsKeepsItsCharacterMapAsItWas() {
        // Lexend, shipped for the page, has no tnum: its map is written back as it came.
        val (source, font) = made("Lexend.ttf")
        assertArrayEquals(source.table("cmap"), font.table("cmap"))
        assertEquals(0, font.s16(font.at("hhea") + 8))
    }

    /** A font file of one table, head, at `offset` and `length` bytes long, in 64 bytes. */
    private fun oneTable(offset: Int, length: Int): ByteArray = ByteBuffer.allocate(64).putInt(0x00010000).putShort(1.toShort())
        .putShort(16.toShort()).putShort(0.toShort()).putShort(0.toShort()).put("head".toByteArray()).putInt(0).putInt(offset)
        .putInt(length).array()

    @Test fun aFileItCannotReadGivesNull() {
        assertNull(InterfaceFont.make(ByteArray(0), 0.9f, 0.2f))
        // A directory of no tables: no head.
        assertNull(InterfaceFont.make(ByteArray(12).also { it[1] = 1 }, 0.9f, 0.2f))
        assertNull(InterfaceFont.make(asset("Literata.ttf").copyOf(4096), 0.9f, 0.2f))
        // A table past the file's end, and a head too short to hold the font's units.
        assertNull(InterfaceFont.make(oneTable(60, 100), 0.9f, 0.2f))
        assertNull(InterfaceFont.make(oneTable(1000, 4), 0.9f, 0.2f))
        assertNull(InterfaceFont.make(oneTable(28, 4), 0.9f, 0.2f))
    }

    @Test fun aTableAtANegativeOffsetGivesNull() {
        // Copied as it was, it asked for 2 GB, and the error passed the catch.
        assertNull(InterfaceFont.make(oneTable(-2_000_000_000, 2_000_000_040), 0.9f, 0.2f))
    }
}
