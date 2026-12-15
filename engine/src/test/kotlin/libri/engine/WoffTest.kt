package libri.engine

import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.text.Woff
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class WoffTest {
    private fun u16(out: ByteArrayOutputStream, v: Int) { out.write(v shr 8); out.write(v) }
    private fun u32(out: ByteArrayOutputStream, v: Int) { u16(out, v ushr 16); u16(out, v) }
    private fun tag(s: String) = s.fold(0) { acc, c -> (acc shl 8) or c.code }

    /** A plain font of two tables laid out as a font file is: sorted, each on four bytes. Its flavor starts with 'F' so [FakeText] reads it. */
    private val tables = listOf("cmap" to ByteArray(300) { (it % 7).toByte() }, "head" to ByteArray(54) { it.toByte() })
    private val flavor = tag("FAKE")

    private fun sfnt(): ByteArray {
        val out = ByteArrayOutputStream()
        u32(out, flavor); u16(out, 2); u16(out, 32); u16(out, 1); u16(out, 0)
        var offset = 12 + 16 * 2
        for ((i, t) in tables.withIndex()) { u32(out, tag(t.first)); u32(out, 1000 + i); u32(out, offset); u32(out, t.second.size); offset += (t.second.size + 3) and 3.inv() }
        for ((_, data) in tables) { out.write(data); repeat(((data.size + 3) and 3.inv()) - data.size) { out.write(0) } }
        return out.toByteArray()
    }

    /** The same font as WOFF: the first table compressed, the second stored. */
    private fun woff(signature: String = "wOFF"): ByteArray {
        val packed = tables.mapIndexed { i, (_, data) ->
            if (i == 1) data else ByteArrayOutputStream().also { o -> val d = Deflater(); d.setInput(data); d.finish(); val b = ByteArray(1024); while (!d.finished()) o.write(b, 0, d.deflate(b)); d.end() }.toByteArray()
        }
        val out = ByteArrayOutputStream()
        u32(out, tag(signature)); u32(out, flavor); u32(out, 0); u16(out, 2); u16(out, 0); u32(out, sfnt().size); u16(out, 1); u16(out, 0)
        repeat(5) { u32(out, 0) }
        var offset = 44 + 20 * 2
        for ((i, t) in tables.withIndex()) { u32(out, tag(t.first)); u32(out, offset); u32(out, packed[i].size); u32(out, t.second.size); u32(out, 1000 + i); offset += packed[i].size }
        for (p in packed) out.write(p)
        return out.toByteArray()
    }

    @Test fun unpacksWoffForThePhoneAndLeavesWoff2Out() {
        assertArrayEquals(sfnt(), Woff.sfnt(woff()))
        assertArrayEquals("a plain font is handed over as it is", sfnt(), Woff.sfnt(sfnt()))
        assertNull(Woff.sfnt(woff("wOF2")))
        assertNull("cut short", Woff.sfnt(woff().copyOf(60)))

        // A book's WOFF font reaches the platform as a plain font; its WOFF2 one leaves the text in the reader's font.
        val text = FakeText()
        val css = "@font-face{font-family:A;src:url(../fonts/a.woff)}@font-face{font-family:nowhere;src:url(../fonts/b.woff2)}p{margin:0}.a{font-family:A}.b{font-family:nowhere}"
        val session = Books.session(Books.epub(listOf("<p class=\"a\">x</p><p class=\"b\">y</p><p>z</p>"), css, mapOf("OEBPS/fonts/a.woff" to woff(), "OEBPS/fonts/b.woff2" to woff("wOF2"))), text)
        val l = ChapterLayout()
        session.layout(0, LayoutSpec(100f, 100f, 16f, "serif"), l)
        assertNotEquals("the WOFF's own face", l.segFace[2], l.segFace[0])
        assertEquals("the reader's font", l.segFace[2], l.segFace[1])
    }
}
