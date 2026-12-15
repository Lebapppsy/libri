package libri.app.kit

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Literata made the interface's, its glyphs untouched: its line heights are the phone's sans-serif's (MVAR dropped so they
 * hold at every weight), and the character map sends each digit to its tabular glyph (tnum), so a changing number does
 * not shift as it counts.
 */
internal object InterfaceFont {
    /** The font with the given ascent and descent (fractions of the em, both positive) and no line gap; null if unreadable. */
    fun make(source: ByteArray, ascent: Float, descent: Float): ByteArray? = try {
        build(source, ascent, descent)
    } catch (e: Exception) {
        null
    }

    /** A table, with its checksum as the source gave it, or null once it is changed and must be summed again. */
    private class Table(val tag: String, val data: ByteArray, var sum: Int?)

    private fun build(source: ByteArray, ascent: Float, descent: Float): ByteArray? {
        val src = ByteBuffer.wrap(source).order(ByteOrder.BIG_ENDIAN)
        val tables = ArrayList<Table>()
        for (i in 0 until u16(src, 4)) {
            val r = 12 + i * 16
            val off = src.getInt(r + 8)
            val len = src.getInt(r + 12)
            // A table outside the file: not one it can read (copied as it is, a bad offset could ask for gigabytes).
            if (off < 0 || len < 0 || off.toLong() + len > source.size) return null
            tables += Table(String(source, r, 4, Charsets.ISO_8859_1), source.copyOfRange(off, off + len), src.getInt(r + 4))
        }
        fun peek(tag: String) = tables.firstOrNull { it.tag == tag }?.data
        // Taken to be changed: its checksum is summed again when the file is written.
        fun table(tag: String) = tables.firstOrNull { it.tag == tag }?.apply { sum = null }?.data
        val head = peek("head") ?: return null
        val upem = u16(ByteBuffer.wrap(head), 18)

        val up = Math.round(ascent * upem)
        val down = Math.round(descent * upem)
        table("hhea")?.let { ByteBuffer.wrap(it).putShort(4, up.toShort()).putShort(6, (-down).toShort()).putShort(8, 0) }
        table("OS/2")?.takeIf { it.size >= 78 }?.let {
            ByteBuffer.wrap(it).putShort(68, up.toShort()).putShort(70, (-down).toShort()).putShort(72, 0)
                .putShort(74, up.toShort()).putShort(76, down.toShort())
        }
        val cmap = peek("cmap")
        val map = cmap?.let { charMap(it) }
        val tabular = peek("GSUB")?.let { tabular(it) }.orEmpty()
        val newMap = if (map != null && tabular.isNotEmpty()) {
            var changed = false
            for (c in '0'.code..'9'.code) {
                val to = map[c]?.let { tabular[it] } ?: continue
                map[c] = to
                changed = true
            }
            if (changed) writeCharMap(map) else null
        } else null
        val out = tables.filter { it.tag != "MVAR" }.map { if (it.tag == "cmap" && newMap != null) Table("cmap", newMap, null) else it }
        return write(out)
    }

    /** Every character of the font's Windows Unicode map (format 4) and its glyph; null when it has none. */
    private fun charMap(cmap: ByteArray): HashMap<Int, Int>? {
        val b = ByteBuffer.wrap(cmap)
        for (i in 0 until u16(b, 2)) {
            val r = 4 + i * 8
            val off = b.getInt(r + 4)
            if (u16(b, r) != 3 || u16(b, r + 2) != 1 || u16(b, off) != 4) continue
            val map = HashMap<Int, Int>()
            val segX2 = u16(b, off + 6)
            val ends = off + 14
            val starts = ends + segX2 + 2
            val deltas = starts + segX2
            val ranges = deltas + segX2
            for (s in 0 until segX2 / 2) {
                val start = u16(b, starts + s * 2)
                val end = u16(b, ends + s * 2)
                val delta = b.getShort(deltas + s * 2).toInt()
                val rangeOffset = u16(b, ranges + s * 2)
                for (c in start..end) {
                    if (c == 0xFFFF) continue
                    val g = if (rangeOffset == 0) (c + delta) and 0xFFFF
                    else u16(b, ranges + s * 2 + rangeOffset + (c - start) * 2).let { if (it == 0) 0 else (it + delta) and 0xFFFF }
                    if (g != 0) map[c] = g
                }
            }
            return map
        }
        return null
    }

    /** A character map of [map] alone: one Windows Unicode subtable, format 4, a segment for each run of glyphs in step. */
    private fun writeCharMap(map: Map<Int, Int>): ByteArray {
        val chars = map.keys.filter { it < 0xFFFF }.sorted()
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val deltas = ArrayList<Int>()
        for (c in chars) {
            val d = (map.getValue(c) - c) and 0xFFFF
            if (ends.isNotEmpty() && ends.last() == c - 1 && deltas.last() == d) ends[ends.size - 1] = c
            else { starts += c; ends += c; deltas += d }
        }
        starts += 0xFFFF; ends += 0xFFFF; deltas += 1
        val segs = starts.size
        val sub = 16 + segs * 8
        val b = ByteBuffer.allocate(4 + 8 + sub)
        b.putShort(0).putShort(1).putShort(3).putShort(1).putInt(12)
        var pow = 1
        var log = 0
        while (pow * 2 <= segs) { pow *= 2; log++ }
        b.putShort(4).putShort(sub.toShort()).putShort(0).putShort((segs * 2).toShort())
            .putShort((pow * 2).toShort()).putShort(log.toShort()).putShort((segs * 2 - pow * 2).toShort())
        for (e in ends) b.putShort(e.toShort())
        b.putShort(0)
        for (s in starts) b.putShort(s.toShort())
        for (d in deltas) b.putShort(d.toShort())
        repeat(segs) { b.putShort(0) }
        return b.array()
    }

    /** What the font's tabular feature (tnum) turns each glyph into, from its single substitutions. */
    private fun tabular(gsub: ByteArray): Map<Int, Int> {
        val b = ByteBuffer.wrap(gsub)
        val features = u16(b, 6)
        val lookups = u16(b, 8)
        val out = HashMap<Int, Int>()
        for (i in 0 until u16(b, features)) {
            val r = features + 2 + i * 6
            if (String(gsub, r, 4, Charsets.ISO_8859_1) != "tnum") continue
            val feature = features + u16(b, r + 4)
            for (k in 0 until u16(b, feature + 2)) {
                val lookup = lookups + u16(b, lookups + 2 + u16(b, feature + 4 + k * 2) * 2)
                val type = u16(b, lookup)
                for (t in 0 until u16(b, lookup + 4)) {
                    var sub = lookup + u16(b, lookup + 6 + t * 2)
                    // An extension holds the subtable further on, with its own type.
                    if (type == 7) {
                        if (u16(b, sub + 2) != 1) continue
                        sub += b.getInt(sub + 4)
                    } else if (type != 1) continue
                    single(b, sub, out)
                }
            }
            if (out.isNotEmpty()) break
        }
        return out
    }

    /** A single substitution subtable's glyphs into [out]. */
    private fun single(b: ByteBuffer, sub: Int, out: HashMap<Int, Int>) {
        val format = u16(b, sub)
        val covered = coverage(b, sub + u16(b, sub + 2))
        when (format) {
            1 -> { val delta = b.getShort(sub + 4).toInt(); for (g in covered) out.putIfAbsent(g, (g + delta) and 0xFFFF) }
            2 -> covered.forEachIndexed { i, g -> if (i < u16(b, sub + 4)) out.putIfAbsent(g, u16(b, sub + 6 + i * 2)) }
        }
    }

    /** A coverage table's glyphs, in coverage order. */
    private fun coverage(b: ByteBuffer, at: Int): List<Int> {
        val list = ArrayList<Int>()
        when (u16(b, at)) {
            1 -> for (i in 0 until u16(b, at + 2)) list += u16(b, at + 4 + i * 2)
            2 -> for (i in 0 until u16(b, at + 2)) {
                val r = at + 4 + i * 6
                for (g in u16(b, r)..u16(b, r + 2)) list += g
            }
        }
        return list
    }

    /**
     * The font file: its table directory, the tables on four-byte boundaries, the whole's checksum in head. Only the
     * changed tables are summed again, not the glyphs.
     */
    private fun write(tables: List<Table>): ByteArray {
        val n = tables.size
        var size = 12 + n * 16
        for (t in tables) size += (t.data.size + 3) and 3.inv()
        val b = ByteBuffer.allocate(size)
        var pow = 1
        var log = 0
        while (pow * 2 <= n) { pow *= 2; log++ }
        b.putInt(0x00010000).putShort(n.toShort()).putShort((pow * 16).toShort()).putShort(log.toShort()).putShort((n * 16 - pow * 16).toShort())
        var at = 12 + n * 16
        var headAt = -1
        var total = 0
        for ((i, t) in tables.withIndex()) {
            if (t.tag == "head") { ByteBuffer.wrap(t.data).putInt(8, 0); t.sum = null; headAt = at }
            val s = t.sum ?: sum(t.data)
            total += s
            val r = 12 + i * 16
            b.position(r)
            b.put(t.tag.toByteArray(Charsets.ISO_8859_1)).putInt(s).putInt(at).putInt(t.data.size)
            b.position(at)
            b.put(t.data)
            at += (t.data.size + 3) and 3.inv()
        }
        val whole = b.array()
        total += sum(whole.copyOfRange(0, 12 + n * 16))
        if (headAt >= 0) ByteBuffer.wrap(whole).putInt(headAt + 8, (0xB1B0AFBAL - (total.toLong() and 0xFFFFFFFFL)).toInt())
        return whole
    }

    /** The table checksum: its bytes as big-endian 32-bit words, zero-padded, summed. */
    private fun sum(data: ByteArray): Int {
        val words = ByteBuffer.wrap(data).asIntBuffer()
        var s = 0
        for (i in 0 until words.limit()) s += words.get(i)
        var tail = 0
        for (k in 0 until 4) tail = (tail shl 8) or (words.limit() * 4 + k).let { if (it < data.size) data[it].toInt() and 0xFF else 0 }
        return s + tail
    }

    private fun u16(b: ByteBuffer, at: Int): Int = b.getShort(at).toInt() and 0xFFFF
}
