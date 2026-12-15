package libri.core

import libri.core.Mp4Writer.bytes
import libri.core.Mp4Writer.concat
import libri.core.Mp4Writer.fakeJpeg
import libri.core.Mp4Writer.fakePng
import libri.core.audio.Id3Info
import libri.core.audio.Id3Picture
import libri.core.audio.id3TagSize
import libri.core.audio.readId3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

// test/helpers/id3-writer.ts: builds synthetic ID3v2.2, v2.3 and v2.4 tags for the tests.

private fun latin1(s: String): ByteArray = ByteArray(s.length) { (s[it].code and 0xff).toByte() }

private fun utf16(s: String, littleEndian: Boolean): ByteArray {
    val out = ByteArray(s.length * 2)
    for (i in s.indices) {
        val u = s[i].code
        out[2 * i] = (if (littleEndian) u and 0xff else u ushr 8).toByte()
        out[2 * i + 1] = (if (littleEndian) u ushr 8 else u and 0xff).toByte()
    }
    return out
}

/**
 * A string in an ID3 text encoding: 0 Latin-1, 1 UTF-16 with BOM ("le" or
 * "be"), 2 UTF-16BE, 3 UTF-8. `terminate` adds the encoding's NUL.
 */
private fun encodeString(s: String, encoding: Int, bom: String = "le", terminate: Boolean = false): ByteArray {
    val encoded = when (encoding) {
        0 -> latin1(s)
        3 -> s.toByteArray(Charsets.UTF_8)
        2 -> utf16(s, false)
        else -> {
            val le = bom == "le"
            concat(if (le) bytes(0xff, 0xfe) else bytes(0xfe, 0xff), utf16(s, le))
        }
    }
    if (!terminate) return encoded
    return concat(encoded, if (encoding == 1 || encoding == 2) bytes(0, 0) else bytes(0))
}

private fun syncsafe(n: Int): ByteArray = bytes((n ushr 21) and 0x7f, (n ushr 14) and 0x7f, (n ushr 7) and 0x7f, n and 0x7f)

private fun be32(n: Int): ByteArray = bytes((n ushr 24) and 0xff, (n ushr 16) and 0xff, (n ushr 8) and 0xff, n and 0xff)

/** Applies unsynchronization: a 0x00 after every 0xFF that precedes 0x00 or 0xE0+ (and at the end). */
private fun unsynchronized(bytes: ByteArray): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    for (i in bytes.indices) {
        val b = bytes[i].toInt() and 0xff
        out.write(b)
        val next = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xff else -1
        if (b == 0xff && (next == -1 || next == 0 || next >= 0xe0)) out.write(0)
    }
    return out.toByteArray()
}

/**
 * A frame. `formatFlags` is the v2.3/v2.4 format flags byte (the second flag byte), written as given;
 * `unsync` (v2.4) unsynchronizes this frame's data and sets its flag; `plainSize` (v2.4) writes the size as a
 * plain 32-bit number, as some broken writers do; `prefix` is inserted before the data (group id, data length
 * indicator).
 */
private fun frame(
    version: Int,
    id: String,
    body: ByteArray,
    formatFlags: Int = 0,
    unsync: Boolean = false,
    plainSize: Boolean = false,
    prefix: ByteArray = ByteArray(0),
): ByteArray {
    var data = concat(prefix, body)
    if (version == 2) {
        val n = data.size
        return concat(latin1(id), bytes((n ushr 16) and 0xff, (n ushr 8) and 0xff, n and 0xff), data)
    }
    var flags = formatFlags
    if (version == 4 && unsync) {
        data = unsynchronized(data)
        flags = flags or 0x02
    }
    val size = if (version == 3 || plainSize) be32(data.size) else syncsafe(data.size)
    return concat(latin1(id), size, bytes(0, flags), data)
}

private fun textFrame(
    version: Int,
    id: String,
    value: String,
    encoding: Int = 3,
    bom: String = "le",
    unsync: Boolean = false,
    plainSize: Boolean = false,
): ByteArray = frame(version, id, concat(bytes(encoding), encodeString(value, encoding, bom)), unsync = unsync, plainSize = plainSize)

private class Id3PictureSpec(val mime: String, val type: Int, val data: ByteArray, val description: String = "", val encoding: Int = 0)

/** APIC (v2.3/v2.4) or PIC (v2.2; `mime` is then the 3-letter format). */
private fun pictureFrame(version: Int, picture: Id3PictureSpec, unsync: Boolean = false, plainSize: Boolean = false): ByteArray {
    val encoding = picture.encoding
    val description = encodeString(picture.description, encoding, terminate = true)
    if (version == 2) {
        return frame(2, "PIC", concat(bytes(encoding), latin1(picture.mime.padEnd(3).substring(0, 3)), bytes(picture.type), description, picture.data))
    }
    return frame(
        version,
        "APIC",
        concat(bytes(encoding), latin1(picture.mime), bytes(0), bytes(picture.type), description, picture.data),
        unsync = unsync,
        plainSize = plainSize,
    )
}

/**
 * A whole tag. `unsync` is the header flag: v2.2/v2.3 unsynchronize the whole tag; v2.4 only sets the flag.
 * `flags` are extra header flag bits.
 */
private fun id3Tag(
    version: Int,
    frames: List<ByteArray>,
    unsync: Boolean = false,
    extendedHeader: Boolean = false,
    footer: Boolean = false,
    padding: Int = 0,
    flags: Int = 0,
): ByteArray {
    var tagFlags = flags
    val parts = ArrayList<ByteArray>()
    if (extendedHeader) {
        tagFlags = tagFlags or 0x40
        // v2.3: size (excluding itself) 6, flags 2 bytes, padding size 4 bytes.
        // v2.4: syncsafe size including itself 6, one flag byte count, one flag byte.
        parts.add(if (version == 3) concat(be32(6), bytes(0, 0), be32(0)) else concat(syncsafe(6), bytes(1, 0)))
    }
    parts.addAll(frames)
    parts.add(ByteArray(padding))
    var body = concat(*parts.toTypedArray())
    if (unsync) {
        tagFlags = tagFlags or 0x80
        if (version < 4) body = unsynchronized(body)
    }
    if (footer) tagFlags = tagFlags or 0x10
    val header = concat(latin1("ID3"), bytes(version, 0, tagFlags), syncsafe(body.size))
    val tail = if (footer) concat(latin1("3DI"), bytes(version, 0, tagFlags), syncsafe(body.size)) else ByteArray(0)
    return concat(header, body, tail)
}

/** Image bytes full of FF E5 and FF 00 pairs that unsynchronization has to escape. */
private val SPIKY = ByteArray(300) { intArrayOf(0xff, 0xe5, 0xff, 0x00, 0x12)[it % 5].toByte() }
private val SPIKY_JPEG = concat(bytes(0xff, 0xd8, 0xff, 0xe0), SPIKY, bytes(0xff, 0xd9))

/** A tag followed by a fake MPEG frame, as at the start of an MP3 file. */
private fun mp3(tag: ByteArray): ByteArray = concat(tag, bytes(0xff, 0xfb, 0x90, 0x64), ByteArray(400))

/** test/id3.test.ts: id3TagSize and readId3. */
class Id3Test {
    // describe('id3TagSize')

    @Test fun is0WithoutAnId3v2Tag() {
        assertEquals(0, id3TagSize(bytes(0xff, 0xfb, 0x90, 0x64, 0, 0, 0, 0, 0, 0)))
        assertEquals(0, id3TagSize(latin1("ID3"))) // too short
        assertEquals(0, id3TagSize(concat(latin1("ID3"), bytes(5, 0, 0), syncsafe(10)))) // unknown version
        assertEquals(0, id3TagSize(concat(latin1("ID3"), bytes(3, 0, 0), bytes(0, 0, 0x80, 0)))) // not syncsafe
    }

    @Test fun decodesTheSyncsafeSizeAndAddsTheHeader() {
        assertEquals(10 + 257, id3TagSize(concat(latin1("ID3"), bytes(3, 0, 0), bytes(0, 0, 2, 1))))
        assertEquals(10 + 0x0fffffff, id3TagSize(concat(latin1("ID3"), bytes(4, 0, 0), bytes(0x7f, 0x7f, 0x7f, 0x7f))))
    }

    @Test fun addsTheV24Footer() {
        val tag = id3Tag(version = 4, footer = true, frames = listOf(textFrame(4, "TIT2", "x")))
        assertEquals(tag.size, id3TagSize(tag))
        assertEquals("x", readId3(mp3(tag))?.title)
    }

    @Test fun measuresTheTagAWriterBuiltPaddingIncluded() {
        val tag = id3Tag(version = 3, padding = 512, frames = listOf(textFrame(3, "TIT2", "Padded", 0)))
        assertEquals(tag.size, id3TagSize(tag.copyOfRange(0, 10)))
    }

    // describe('readId3')

    @Test fun returnsNullWithoutATag() {
        assertNull(readId3(bytes(0xff, 0xfb, 0x90, 0x64, 1, 2, 3, 4, 5, 6, 7, 8)))
        assertNull(readId3(ByteArray(0)))
    }

    @Test fun readsAV23TagInEveryTextEncoding() {
        val tag = id3Tag(
            version = 3,
            padding = 64,
            frames = listOf(
                // Encoding 0 with 0x92, the Windows-1252 right single quote.
                frame(3, "TIT2", concat(bytes(0), latin1("Don"), bytes(0x92), latin1("t Look Été"))),
                textFrame(3, "TPE1", "Björk 中文", 1, bom = "le"),
                textFrame(3, "TALB", "Big 📚 Endian", 1, bom = "be"),
                textFrame(3, "TRCK", "3/12", 0),
            ),
        )
        val result = readId3(mp3(tag))
        assertEquals(Id3Info("Don’t Look Été", "Björk 中文", "Big 📚 Endian", 3, null, tag.size), result)
    }

    @Test fun readsAV24TagWithUtf8Utf16beAndSyncsafeFrameSizes() {
        val cover = fakeJpeg(1000) // > 127 bytes: syncsafe and plain sizes differ
        val tag = id3Tag(
            version = 4,
            frames = listOf(
                textFrame(4, "TIT2", "Kapitel 1\u0000Second value", 3),
                textFrame(4, "TPE1", "Wide Artist", 2),
                textFrame(4, "TALB", "  Spaced Album  ", 3),
                textFrame(4, "TRCK", "07", 3),
                pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, description = "Cover", data = cover)),
            ),
        )
        assertEquals(Id3Info("Kapitel 1", "Wide Artist", "Spaced Album", 7, Id3Picture("image/jpeg", cover), tag.size), readId3(tag))
    }

    @Test fun readsPlainNonSyncsafeFrameSizesInAV24Tag() {
        val cover = fakePng(700)
        val tag = id3Tag(
            version = 4,
            frames = listOf(
                pictureFrame(4, Id3PictureSpec(mime = "image/png", type = 3, data = cover), plainSize = true),
                textFrame(4, "TIT2", "After the picture", 3, plainSize = true),
            ),
        )
        val result = readId3(tag)
        assertArrayEquals(cover, result?.picture?.data)
        assertEquals("After the picture", result?.title)
    }

    @Test fun tellsAPlainV24SizeFromASyncsafeOneWhenBothReadingsArePossible() {
        // APIC data of 336 bytes: plain size 00 00 01 50, which also reads as syncsafe 208.
        val cover = fakeJpeg(336 - (1 + "image/jpeg".length + 1 + 1 + 1))
        val tag = id3Tag(
            version = 4,
            frames = listOf(
                pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, data = cover), plainSize = true),
                textFrame(4, "TIT2", "Next frame", 3),
            ),
        )
        assertArrayEquals(bytes(0, 0, 1, 0x50), tag.copyOfRange(14, 18))
        val result = readId3(tag)
        assertArrayEquals(cover, result?.picture?.data)
        assertEquals("Next frame", result?.title)
    }

    @Test fun undoesWholeTagUnsynchronizationV23() {
        val tag = id3Tag(
            version = 3,
            unsync = true,
            frames = listOf(textFrame(3, "TIT2", "Unsync", 0), pictureFrame(3, Id3PictureSpec(mime = "image/jpeg", type = 3, data = SPIKY_JPEG))),
        )
        assertTrue(unsynchronized(SPIKY_JPEG).size > SPIKY_JPEG.size)
        val result = readId3(tag)
        assertEquals("Unsync", result?.title)
        assertArrayEquals(SPIKY_JPEG, result?.picture?.data)
    }

    @Test fun undoesPerFrameUnsynchronizationV24() {
        val tag = id3Tag(
            version = 4,
            frames = listOf(
                pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, data = SPIKY_JPEG), unsync = true),
                textFrame(4, "TIT2", "Frame unsync", 3),
            ),
        )
        val result = readId3(tag)
        assertArrayEquals(SPIKY_JPEG, result?.picture?.data)
        assertEquals("Frame unsync", result?.title)
    }

    @Test fun undoesUnsynchronizationOfEveryFrameWhenTheV24HeaderFlagIsSet() {
        val frames = listOf(
            pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, data = SPIKY_JPEG), unsync = true),
            textFrame(4, "TALB", "Flagged", 3),
        )
        val result = readId3(id3Tag(version = 4, unsync = true, frames = frames))
        assertArrayEquals(SPIKY_JPEG, result?.picture?.data)
        assertEquals("Flagged", result?.album)
    }

    // it.each([3, 4])('skips a v2.%i extended header')
    private fun skipsAnExtendedHeader(version: Int) {
        val tag = id3Tag(version = version, extendedHeader = true, frames = listOf(textFrame(version, "TIT2", "Extended", 3)))
        assertEquals("Extended", readId3(tag)?.title)
    }

    @Test fun skipsAV23ExtendedHeader() = skipsAnExtendedHeader(3)

    @Test fun skipsAV24ExtendedHeader() = skipsAnExtendedHeader(4)

    @Test fun dropsTheV24GroupIdAndDataLengthIndicator() {
        val body = concat(bytes(3), "Grouped".toByteArray(Charsets.UTF_8))
        val tag = id3Tag(version = 4, frames = listOf(frame(4, "TIT2", body, formatFlags = 0x41, prefix = concat(bytes(7), syncsafe(body.size)))))
        assertEquals("Grouped", readId3(tag)?.title)
    }

    @Test fun skipsCompressedAndEncryptedFramesAndReadsTheRest() {
        val tag = id3Tag(
            version = 3,
            frames = listOf(
                frame(3, "TIT2", concat(bytes(0, 0, 0, 9), bytes(0x78, 0x9c, 1, 2, 3)), formatFlags = 0x80),
                frame(3, "TPE1", concat(bytes(0x80), bytes(9, 9, 9)), formatFlags = 0x40),
                textFrame(3, "TALB", "Readable", 0),
                textFrame(3, "TIT2", "Second title frame", 0),
            ),
        )
        val result = readId3(tag)
        assertEquals("Second title frame", result?.title)
        assertNull(result?.artist)
        assertEquals("Readable", result?.album)
    }

    @Test fun prefersTheFrontCoverOverEarlierPictures() {
        val other = fakePng(80)
        val front = fakeJpeg(90)
        val tag = id3Tag(
            version = 3,
            frames = listOf(
                pictureFrame(3, Id3PictureSpec(mime = "image/png", type = 0, description = "Back", data = other)),
                pictureFrame(3, Id3PictureSpec(mime = "image/jpeg", type = 3, description = "Front", encoding = 1, data = front)),
            ),
        )
        assertEquals(Id3Picture("image/jpeg", front), readId3(tag)?.picture)
    }

    @Test fun takesAnyPictureWhenThereIsNoFrontCoverAndFixesSloppyMimeTypes() {
        val image = fakeJpeg(50)
        val tag = id3Tag(version = 3, frames = listOf(pictureFrame(3, Id3PictureSpec(mime = "image/jpg", type = 4, data = image))))
        assertEquals(Id3Picture("image/jpeg", image), readId3(tag)?.picture)

        val png = fakePng(60)
        val empty = id3Tag(version = 4, frames = listOf(pictureFrame(4, Id3PictureSpec(mime = "", type = 3, data = png))))
        assertEquals("image/png", readId3(empty)?.picture?.mime)

        val unknown = bytes(1, 2, 3, 4, 5)
        val webp = id3Tag(version = 4, frames = listOf(pictureFrame(4, Id3PictureSpec(mime = "Image/WebP", type = 3, data = unknown))))
        assertEquals("image/webp", readId3(webp)?.picture?.mime)
    }

    @Test fun ignoresAPictureGivenAsALink() {
        val tag = id3Tag(version = 3, frames = listOf(pictureFrame(3, Id3PictureSpec(mime = "-->", type = 3, data = latin1("http://example.com/c.jpg")))))
        assertNull(readId3(tag)?.picture)
    }

    @Test fun copiesThePictureOutOfTheHeadBuffer() {
        val image = fakeJpeg(40)
        val head = id3Tag(version = 4, frames = listOf(pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, data = image))))
        val picture = readId3(head)?.picture
        head.fill(0)
        assertArrayEquals(image, picture?.data)
    }

    @Test fun readsAnId3v22Tag() {
        val cover = fakePng(120)
        val tag = id3Tag(
            version = 2,
            frames = listOf(
                textFrame(2, "TT2", "Old Title", 0),
                textFrame(2, "TP1", "Old Artist", 1),
                textFrame(2, "TAL", "Old Album", 0),
                textFrame(2, "TRK", "11/20", 0),
                pictureFrame(2, Id3PictureSpec(mime = "PNG", type = 3, data = cover)),
            ),
        )
        assertEquals(Id3Info("Old Title", "Old Artist", "Old Album", 11, Id3Picture("image/png", cover), tag.size), readId3(tag))
    }

    @Test fun undoesUnsynchronizationInAV22Tag() {
        val tag = id3Tag(version = 2, unsync = true, frames = listOf(pictureFrame(2, Id3PictureSpec(mime = "JPG", type = 3, data = SPIKY_JPEG))))
        assertArrayEquals(SPIKY_JPEG, readId3(tag)?.picture?.data)
    }

    @Test fun ignoresAV22TagMarkedCompressed() {
        val tag = id3Tag(version = 2, flags = 0x40, frames = listOf(textFrame(2, "TT2", "Hidden", 0)))
        val result = readId3(tag)
        assertNull(result?.title)
        assertEquals(tag.size, result?.tagSize)
    }

    @Test fun readsTrackNumbers() {
        fun track(value: String): Int? = readId3(id3Tag(version = 4, frames = listOf(textFrame(4, "TRCK", value, 3))))?.track
        assertEquals(3, track("3/12"))
        assertEquals(12, track("012"))
        assertEquals(5, track(" 5 "))
        assertNull(track("A side"))
        assertNull(track("99999999999999999999999"))
    }

    @Test fun returnsTheFramesBeforeATruncation() {
        val tag = id3Tag(
            version = 3,
            frames = listOf(textFrame(3, "TIT2", "Complete", 0), pictureFrame(3, Id3PictureSpec(mime = "image/jpeg", type = 3, data = fakeJpeg(500)))),
        )
        val result = readId3(tag.copyOfRange(0, 200))
        assertEquals("Complete", result?.title)
        assertNull(result?.picture)
        assertEquals(tag.size, result?.tagSize)
    }

    @Test fun stopsAtGarbageBetweenFrames() {
        val tag = id3Tag(
            version = 3,
            frames = listOf(textFrame(3, "TIT2", "Before", 0), latin1("\u0001\u0002garbage!!"), textFrame(3, "TPE1", "After", 0)),
        )
        val result = readId3(tag)
        assertEquals("Before", result?.title)
        assertNull(result?.artist)
    }

    @Test fun survivesRandomCorruption() {
        val tag = id3Tag(
            version = 4,
            extendedHeader = true,
            frames = listOf(
                textFrame(4, "TIT2", "Fuzz", 1),
                textFrame(4, "TRCK", "1/2", 0),
                pictureFrame(4, Id3PictureSpec(mime = "image/jpeg", type = 3, encoding = 1, description = "d", data = SPIKY_JPEG), unsync = true),
            ),
        )
        var state = 7
        val random = {
            state = state * 1_103_515_245 + 12_345
            (state.toLong() and 0xffffffffL) / 4294967296.0
        }
        for (n in 0 until 500) {
            val copy = tag.copyOf()
            for (k in 0 until 3) {
                val at = 3 + floor(random() * (copy.size - 3)).toInt()
                copy[at] = floor(random() * 256).toInt().toByte()
            }
            val cut = copy.copyOfRange(0, floor(random() * copy.size).toInt() + 1)
            readId3(cut) // must not throw
        }
    }
}
