package libri.core

import libri.core.Mp4Writer.ChapterTrackSpec
import libri.core.Mp4Writer.NeroChapter
import libri.core.Mp4Writer.box
import libri.core.Mp4Writer.buildM4b
import libri.core.Mp4Writer.chpl
import libri.core.Mp4Writer.concat
import libri.core.Mp4Writer.fakeJpeg
import libri.core.Mp4Writer.fakePng
import libri.core.Mp4Writer.fourcc
import libri.core.Mp4Writer.ftyp
import libri.core.Mp4Writer.fullBox
import libri.core.Mp4Writer.ilstCover
import libri.core.Mp4Writer.ilstText
import libri.core.Mp4Writer.indexOfBytes
import libri.core.Mp4Writer.largeBox
import libri.core.Mp4Writer.meta
import libri.core.Mp4Writer.mvhd
import libri.core.Mp4Writer.stco
import libri.core.Mp4Writer.stsc
import libri.core.Mp4Writer.stsz
import libri.core.Mp4Writer.stszConstant
import libri.core.Mp4Writer.stts
import libri.core.Mp4Writer.textSample
import libri.core.Mp4Writer.trak
import libri.core.Mp4Writer.u32
import libri.core.Mp4Writer.udta
import libri.core.Mp4Writer.Movie
import libri.core.Mp4Writer.zeros
import libri.core.audio.AudioChapter
import libri.core.audio.CoverRef
import libri.core.audio.MAX_MOOV_BYTES
import libri.core.audio.Mp4Error
import libri.core.audio.Mp4Info
import libri.core.audio.RangeReader
import libri.core.audio.readMp4Info
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.floor

private class RecordedReads(val read: RangeReader, val requests: MutableList<LongArray>)

/** A reader over an in-memory file that rejects malformed requests and records them. */
private fun readerFor(file: ByteArray): RecordedReads {
    val requests = ArrayList<LongArray>()
    val read: RangeReader = { start, end ->
        if (start < 0 || end < start || end > file.size) throw IllegalArgumentException("bad range $start..$end of ${file.size}")
        requests.add(longArrayOf(start, end))
        file.copyOfRange(start.toInt(), end.toInt())
    }
    return RecordedReads(read, requests)
}

private fun info(file: ByteArray): Mp4Info = readMp4Info(readerFor(file).read, file.size.toLong())

private val TITLES = listOf("Opening Credits", "Chapter One: The Beginning", "Chapter Two")

/** Chapter samples of 60 s, 120 s and 30 s at a 1000 Hz timescale. */
private fun threeChapters(): ChapterTrackSpec = ChapterTrackSpec(
    samples = TITLES.map { textSample(it, encd = true) },
    durations = listOf(60_000, 120_000, 30_000),
    timescale = 1000,
)

private val THREE_EXPECTED = listOf(
    AudioChapter("Opening Credits", 0),
    AudioChapter("Chapter One: The Beginning", 60_000),
    AudioChapter("Chapter Two", 180_000),
)

/** The chunk offsets of the chapter track in a file built by buildM4b (the second stco). */
private fun chunkOffsetsOf(file: ByteArray, count: Int): List<Long> {
    val marker = fourcc("stco")
    val first = indexOfBytes(file, marker)
    val second = indexOfBytes(file.copyOfRange(first + 4, file.size), marker) + first + 4
    val view = second + 8
    return List(count) { i -> Mp4Writer.readU32(file, view + 4 + 4 * i) }
}

private val NERO = listOf(
    NeroChapter("Intro", 0),
    NeroChapter("Part élève", 600_000_000), // 60 s in 100 ns units
    NeroChapter("Finale", 18_000_000_000), // 30 min
)
private val NERO_EXPECTED = listOf(
    AudioChapter("Intro", 0),
    AudioChapter("Part élève", 60_000),
    AudioChapter("Finale", 1_800_000),
)

private val ITEMS = listOf(
    ilstText("©nam", "The Long Road"),
    ilstText("©ART", "Ann Author"),
    ilstText("aART", "Album Artist"),
    ilstText("©alb", "The Long Road (Unabridged)"),
    ilstText("©wrt", "Composer Narrator"),
    ilstText("©nrt", "Ned Narrator"),
)

/** A small deterministic PRNG for the fuzz tests. */
private fun prng(seed: Int): () -> Double {
    var state = seed
    return {
        state = state * 1_664_525 + 1_013_904_223
        (state.toLong() and 0xffffffffL) / 4294967296.0
    }
}

/** Gives the info or the Mp4Error; any other error fails the test. */
private fun survive(file: ByteArray): Any = try {
    info(file)
} catch (error: Mp4Error) {
    error
}

private fun randomBytes(length: Int, random: () -> Double): ByteArray = ByteArray(length) { floor(random() * 256).toInt().toByte() }

/** test/mp4.test.ts: readMp4Info. */
class Mp4Test {
    private fun assertNoTags(result: Mp4Info) {
        assertNull(result.title)
        assertNull(result.author)
        assertNull(result.album)
        assertNull(result.narrator)
        assertNull(result.cover)
    }

    // describe('readMp4Info: duration')

    @Test fun readsAnMvhdVersion0Duration() {
        val file = buildM4b(mvhd = Movie(0, 1000, 123_456)).file
        val result = info(file)
        assertEquals(123_456L, result.durationMs)
        assertEquals(emptyList<AudioChapter>(), result.chapters)
        assertNoTags(result)
    }

    @Test fun readsAnMvhdVersion1DurationBeyond32Bits() {
        val duration = 44_100L * 3600 * 30 // 30 hours at 44.1 kHz: more than 2^32 ticks
        val file = buildM4b(mvhd = Movie(1, 44_100, duration)).file
        assertEquals(30L * 3600 * 1000, info(file).durationMs)
    }

    @Test fun convertsTheTimescaleAndRoundsToWholeMilliseconds() {
        val file = buildM4b(mvhd = Movie(0, 600, 1001)).file
        assertEquals(1668L, info(file).durationMs)
    }

    @Test fun fallsBackToTheLongestTrackWhenMvhdIsMissing() {
        val file = buildM4b(mvhd = null, chapterTrack = threeChapters()).file
        // The audio track lasts 44100 ticks at 44.1 kHz; the chapter track 210 s.
        assertEquals(210_000L, info(file).durationMs)
    }

    // describe('readMp4Info: QuickTime chapter track')

    @Test fun readsTitlesAndStartTimesIgnoringTrailingEncdAtomsMoovAfterMdat() {
        val built = buildM4b(chapterTrack = threeChapters())
        assertTrue(built.moovStart > built.mdatPayloadStart)
        assertEquals(THREE_EXPECTED, info(built.file).chapters)
    }

    @Test fun readsAFileWithMoovBeforeMdat() {
        val built = buildM4b(moovFirst = true, chapterTrack = threeChapters())
        assertTrue(built.moovStart < built.mdatPayloadStart)
        assertEquals(THREE_EXPECTED, info(built.file).chapters)
    }

    @Test fun decodesUtf16TitlesWithEitherByteOrderMarkAndStylAtoms() {
        val titles = listOf("Kapitel Über", "第一章", "Ear 🎧 buds")
        val samples = listOf(
            textSample(titles[0], encoding = "utf16be", styl = true),
            textSample(titles[1], encoding = "utf16le"),
            textSample(titles[2], encoding = "utf16be", encd = true),
        )
        val file = buildM4b(chapterTrack = ChapterTrackSpec(samples, listOf(1000, 1000, 1000), 1000)).file
        assertEquals(titles, info(file).chapters.map { it.title })
    }

    @Test fun decodesUtf8TitlesWithNonAsciiLetters() {
        val samples = listOf(textSample("Prólogo"), textSample("الفصل ١"))
        val file = buildM4b(chapterTrack = ChapterTrackSpec(samples, listOf(5, 5), 1)).file
        assertEquals(listOf(AudioChapter("Prólogo", 0), AudioChapter("الفصل ١", 5000)), info(file).chapters)
    }

    @Test fun handlesAConstantStszSampleSize() {
        val samples = TITLES.map { textSample(it, padTo = 64) }
        val file = buildM4b(chapterTrack = threeChapters().copy(samples = samples, constantSize = true)).file
        assertEquals(THREE_EXPECTED, info(file).chapters)
    }

    @Test fun walksSeveralChunksThroughStscRuns() {
        val titles = listOf("One", "Two", "Three", "Four", "Five", "Six")
        val file = buildM4b(
            gap = 20_000,
            chapterTrack = ChapterTrackSpec(
                samples = titles.map { textSample(it, encd = true) },
                durations = listOf(10, 20, 30, 40, 50, 60),
                timescale = 10,
                chunks = listOf(2, 2, 1, 1), // stsc runs: chunk 1 -> 2 per chunk, chunk 3 -> 1 per chunk
            ),
        ).file
        assertEquals(
            listOf(
                AudioChapter("One", 0),
                AudioChapter("Two", 1000),
                AudioChapter("Three", 3000),
                AudioChapter("Four", 6000),
                AudioChapter("Five", 10_000),
                AudioChapter("Six", 15_000),
            ),
            info(file).chapters,
        )
    }

    @Test fun readsCo64ChunkOffsetsA64BitMdatAndA64BitMoov() {
        val built = buildM4b(mdat64 = true, moov64 = true, chapterTrack = threeChapters().copy(co64 = true, chunks = listOf(1, 2)))
        assertEquals(1, built.file[built.moovStart + 3].toInt()) // size field 1: largesize follows
        assertEquals(THREE_EXPECTED, info(built.file).chapters)
    }

    @Test fun acceptsTheSbtlHandlerAndAMdhdTimescaleOtherThanTheMovie() {
        val file = buildM4b(
            chapterTrack = threeChapters().copy(handler = "sbtl", timescale = 44_100, durations = listOf(44_100, 88_200, 1)),
        ).file
        assertEquals(listOf(0L, 1000L, 3000L), info(file).chapters.map { it.startMs })
    }

    @Test fun skipsAReferencedChapterPictureVideoTrackAndUsesTheTextTrack() {
        val video = trak(
            id = 3,
            handler = "vide",
            timescale = 1000,
            duration = 210_000,
            stbl = listOf(stts(listOf(1 to 210_000)), stsc(listOf(1 to 1)), stsz(listOf(4)), stco(listOf(0))),
        )
        val file = buildM4b(chapterTrack = threeChapters(), chapRefs = listOf(3, 2), extraTracks = listOf(video)).file
        assertEquals(THREE_EXPECTED, info(file).chapters)
    }

    @Test fun ignoresATextTrackThatNoTrefChapNames() {
        val file = buildM4b(chapterTrack = threeChapters(), chapRefs = emptyList()).file
        assertEquals(emptyList<AudioChapter>(), info(file).chapters)
    }

    @Test fun startsTheFirstChapterAt0AndNamesUntitledChapters() {
        val samples = listOf(textSample(""), textSample("Real Start"), textSample(""))
        val durations = listOf(2000L, 3000L, 4000L)
        val file = buildM4b(chapterTrack = ChapterTrackSpec(samples, durations, 1000)).file
        assertEquals(
            listOf(AudioChapter("Chapter 1", 0), AudioChapter("Real Start", 2000), AudioChapter("Chapter 3", 5000)),
            info(file).chapters,
        )
    }

    @Test fun keepsChaptersWhoseSamplesLieInTheFileAndDropsTheRest() {
        val good = buildM4b(chapterTrack = threeChapters().copy(chunks = listOf(1, 1, 1)))
        // The same layout (moov is after mdat), with the last chunk far beyond the end of the file.
        val offsets = chunkOffsetsOf(good.file, 3)
        val bad = buildM4b(
            chapterTrack = threeChapters().copy(chunks = listOf(1, 1, 1), offsetsOverride = listOf(offsets[0], offsets[1], 0x7fff_0000L)),
        )
        assertEquals(3, info(good.file).chapters.size)
        assertEquals(THREE_EXPECTED.subList(0, 2), info(bad.file).chapters)
    }

    // describe('readMp4Info: Nero chpl'), it.each('reads %s')

    @Test fun readsVersion0U8Count() {
        val file = buildM4b(udta = listOf(chpl(0, "u8", NERO))).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    @Test fun readsVersion0U32Count() {
        val file = buildM4b(udta = listOf(chpl(0, "u32", NERO))).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    @Test fun readsVersion1ReservedU8CountFfmpeg() {
        val file = buildM4b(udta = listOf(chpl(1, "u8", NERO))).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    @Test fun readsVersion1ReservedU32CountMp4v2() {
        val file = buildM4b(udta = listOf(chpl(1, "u32", NERO))).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    // Each title sample must not be held whole, up to its 64 KB, all of them (10,000) at once. A title is read to its
    // own length, a kilobyte at most; what pads its sample is not kept.
    @Test fun aChapterTitleIsReadToItsOwnLengthAndNoFurtherThanAKilobyte() {
        val spec = ChapterTrackSpec(
            samples = listOf(textSample("Short", padTo = 60_000), textSample("a".repeat(5000))),
            durations = listOf(1000, 1000),
            timescale = 1000,
        )
        val chapters = info(buildM4b(chapterTrack = spec).file).chapters
        assertEquals("Short", chapters[0].title)
        assertEquals(1024, chapters[1].title.length)
    }

    @Test fun readsMoreThan255ChaptersWithA32BitCount() {
        val chapters = List(300) { i -> NeroChapter("C${i + 1}", i * 10_000_000L) }
        val file = buildM4b(udta = listOf(chpl(1, "u32", chapters))).file
        val result = info(file).chapters
        assertEquals(300, result.size)
        assertEquals(AudioChapter("C300", 299_000), result[299])
    }

    @Test fun sortsEntriesWrittenOutOfOrderAndStartsTheFirstAt0() {
        val file = buildM4b(udta = listOf(chpl(1, "u8", listOf(NeroChapter("B", 50_000_000), NeroChapter("A", 10_000_000))))).file
        assertEquals(listOf(AudioChapter("A", 0), AudioChapter("B", 5000)), info(file).chapters)
    }

    @Test fun returnsTheEntriesThatFitWhenTheCountIsTooLarge() {
        val good = chpl(0, "u8", NERO)
        val lying = good.copyOf()
        lying[12] = 9 // the u8 count after the full-box header: 9 entries claimed, 3 present
        val file = buildM4b(udta = listOf(lying)).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    // describe('readMp4Info: both chapter kinds')

    @Test fun prefersTheQuickTimeChapterTrack() {
        val file = buildM4b(chapterTrack = threeChapters(), udta = listOf(chpl(1, "u8", NERO))).file
        assertEquals(THREE_EXPECTED, info(file).chapters)
    }

    @Test fun usesChplWhenTheChapterTrackHasNoUsableSamples() {
        val file = buildM4b(
            chapterTrack = threeChapters().copy(chunks = listOf(3), offsetsOverride = listOf(0x7000_0000L)),
            udta = listOf(chpl(1, "u8", NERO)),
        ).file
        assertEquals(NERO_EXPECTED, info(file).chapters)
    }

    // describe('readMp4Info: iTunes metadata')

    @Test fun readsTitleAuthorAlbumAndNarrator() {
        val result = info(buildM4b(udta = listOf(meta(ITEMS))).file)
        assertEquals("The Long Road", result.title)
        assertEquals("Ann Author", result.author)
        assertEquals("The Long Road (Unabridged)", result.album)
        assertEquals("Ned Narrator", result.narrator)
        assertNull(result.cover)
    }

    @Test fun fallsBackToAartForTheAuthorAndWrtForTheNarrator() {
        val result = info(buildM4b(udta = listOf(meta(listOf(ilstText("aART", "Album Artist"), ilstText("©wrt", "Composer Narrator"))))).file)
        assertEquals("Album Artist", result.author)
        assertEquals("Composer Narrator", result.narrator)
        assertNull(result.title)
    }

    @Test fun readsAQuickTimeStyleMetaBoxWithoutVersionAndFlags() {
        val file = buildM4b(udta = listOf(meta(ITEMS, plain = true))).file
        assertEquals("The Long Road", info(file).title)
    }

    @Test fun readsTagsFromMoovMetaWhenUdtaHasNone() {
        val file = buildM4b(moovExtra = listOf(meta(listOf(ilstText("©nam", "Moov Meta"))))).file
        assertEquals("Moov Meta", info(file).title)
    }

    // it.each('gives the %s cover as a file range')
    private fun givesTheCoverAsAFileRange(type: Int, image: ByteArray, mime: String) {
        val built = buildM4b(udta = listOf(meta(ITEMS + ilstCover(type, image))))
        val recorded = readerFor(built.file)
        val result = readMp4Info(recorded.read, built.file.size.toLong())
        assertEquals(CoverRef(indexOfBytes(built.file, image).toLong(), image.size.toLong(), mime), result.cover)
        val cover = result.cover ?: throw AssertionError("no cover")
        assertArrayEquals(image, built.file.copyOfRange(cover.offset.toInt(), (cover.offset + cover.size).toInt()))
        assertTrue(recorded.requests.size > 0)
    }

    @Test fun givesTheJpegCoverAsAFileRange() = givesTheCoverAsAFileRange(13, fakeJpeg(300), "image/jpeg")

    @Test fun givesThePngCoverAsAFileRange() = givesTheCoverAsAFileRange(14, fakePng(200), "image/png")

    @Test fun givesTheUntypedPngSniffedCoverAsAFileRange() = givesTheCoverAsAFileRange(0, fakePng(90), "image/png")

    @Test fun givesTheUnknownBytesCoverAsAFileRange() =
        givesTheCoverAsAFileRange(0, ByteArray(40) { (it + 1).toByte() }, "application/octet-stream")

    @Test fun takesTheFirstOfSeveralCoverImagesWithMoovFirst() {
        val first = fakeJpeg(120)
        val built = buildM4b(moovFirst = true, udta = listOf(meta(listOf(ilstCover(13, first, fakePng(80))))))
        assertEquals(CoverRef(indexOfBytes(built.file, first).toLong(), first.size.toLong(), "image/jpeg"), info(built.file).cover)
    }

    @Test fun readsChaptersTagsAndCoverTogether() {
        val image = fakeJpeg(500)
        val file = buildM4b(chapterTrack = threeChapters(), udta = listOf(chpl(1, "u8", NERO), meta(ITEMS + ilstCover(13, image)))).file
        val result = info(file)
        assertEquals(THREE_EXPECTED, result.chapters)
        assertEquals("The Long Road", result.title)
        assertEquals(500L, result.cover?.size)
    }

    // describe('readMp4Info: reads little')

    @Test fun neverReadsMdatWholesale() {
        val built = buildM4b(
            gap = 1024 * 1024, // 1 MiB of audio before, between and after the chunks
            chapterTrack = threeChapters().copy(chunks = listOf(1, 1, 1)),
            udta = listOf(meta(listOf(ilstCover(13, fakeJpeg(2000))))),
        )
        assertTrue(built.file.size > 4 * 1024 * 1024)
        val recorded = readerFor(built.file)
        val result = readMp4Info(recorded.read, built.file.size.toLong())
        assertEquals(THREE_EXPECTED, result.chapters)

        val total = recorded.requests.sumOf { it[1] - it[0] }
        assertTrue(total < built.moovSize + 4096)
        val mdatEnd = built.moovStart.toLong()
        for ((s, e) in recorded.requests.map { it[0] to it[1] }) {
            val inMdat = maxOf(0L, minOf(e, mdatEnd) - maxOf(s, built.mdatPayloadStart.toLong()))
            assertTrue(inMdat < 1024)
        }
    }

    @Test fun readsNeighboringTitleSamplesInOneRequest() {
        val built = buildM4b(chapterTrack = threeChapters())
        val recorded = readerFor(built.file)
        readMp4Info(recorded.read, built.file.size.toLong())
        // ftyp header, mdat header, moov header, moov, one read for the three titles.
        assertEquals(5, recorded.requests.size)
    }

    @Test fun refusesAMoovBoxLargerThan64MibWithoutReadingIt() {
        val head = concat(ftyp(), u32(MAX_MOOV_BYTES + 1024), fourcc("moov"), mvhd(0, 1000, 1000))
        val fileSize = 100L * 1024 * 1024
        val requests = ArrayList<LongArray>()
        val read: RangeReader = { start, end ->
            requests.add(longArrayOf(start, end))
            head.copyOfRange(minOf(start, head.size.toLong()).toInt(), minOf(end, head.size.toLong()).toInt())
        }
        try {
            readMp4Info(read, fileSize)
            fail("no Mp4Error")
        } catch (e: Mp4Error) {
            assertTrue(e.message!!.contains("64 MiB"))
        }
        try {
            readMp4Info(read, fileSize)
            fail("no Mp4Error")
        } catch (_: Mp4Error) {
        }
        assertTrue(requests.maxOf { it[1] - it[0] } <= 16)
    }

    // describe('readMp4Info: damaged input')

    private val rich = buildM4b(
        chapterTrack = threeChapters().copy(chunks = listOf(2, 1)),
        udta = listOf(chpl(1, "u8", NERO), meta(listOf(ilstText("©nam", "Damaged"), ilstCover(13, fakeJpeg(100))))),
    ).file

    private fun assertMp4Error(file: ByteArray) {
        try {
            info(file)
            fail("no Mp4Error")
        } catch (_: Mp4Error) {
        }
    }

    @Test fun rejectsAFileWithoutMoovWithAnMp4Error() {
        assertMp4Error(concat(ftyp(), box("mdat", ByteArray(100))))
        assertMp4Error(ByteArray(0))
        assertMp4Error(byteArrayOf(0, 0, 0))
    }

    @Test fun survivesRandomBytes() {
        val random = prng(1)
        for (n in 0 until 200) {
            val length = floor(random() * 600).toInt()
            survive(randomBytes(length, random))
        }
    }

    @Test fun survivesRandomBytesAfterAValidHeader() {
        val random = prng(2)
        for (n in 0 until 200) {
            val tail = randomBytes(64 + floor(random() * 400).toInt(), random)
            survive(concat(ftyp(), u32(8L + tail.size), fourcc("moov"), tail))
        }
    }

    @Test fun survivesTruncationAtEveryPoint() {
        for (cut in 0..rich.size step 7) survive(rich.copyOfRange(0, cut))
    }

    @Test fun readsWhatItCanFromAMoovCutShort() {
        val built = buildM4b(udta = listOf(meta(listOf(ilstText("©nam", "Kept")))), chapterTrack = threeChapters())
        // moov is last: dropping its final bytes cuts into udta/meta but keeps mvhd and the tracks.
        val result = info(built.file.copyOfRange(0, built.file.size - 3))
        assertEquals(3_600_000L, result.durationMs)
        assertEquals(THREE_EXPECTED, result.chapters)
    }

    @Test fun survivesCorruptedBytesAnywhereInMoov() {
        val random = prng(3)
        val moovStart = indexOfBytes(rich, fourcc("moov")) - 4
        for (n in 0 until 400) {
            val file = rich.copyOf()
            val flips = 1 + floor(random() * 4).toInt()
            for (k in 0 until flips) {
                val at = moovStart + floor(random() * (file.size - moovStart)).toInt()
                file[at] = (if (random() < 0.5) 0xff else floor(random() * 256).toInt()).toByte()
            }
            survive(file)
        }
    }

    @Test fun boundsHugeSampleCountsAndOddStscEntries() {
        val runs = listOf(
            0L to 0xffff_ffffL, // first chunk 0 and a vast samples-per-chunk
            5L to 1L,
            2L to 7L, // first chunks going backwards
        )
        val hostile = trak(
            id = 2,
            handler = "text",
            timescale = 1000,
            duration = 1000,
            stbl = listOf(
                stts(listOf(0xffff_ffffL to 1)),
                fullBox("stsc", 0, 0, u32(runs.size.toLong()), *runs.flatMap { (f, n) -> listOf(u32(f), u32(n), u32(1)) }.toTypedArray()),
                stszConstant(4, 0xffff_ffffL),
                stco(listOf(100, 100, 100)),
            ),
        )
        val file = buildM4b(chapRefs = listOf(2), extraTracks = listOf(hostile)).file
        val started = System.currentTimeMillis()
        val result = survive(file)
        assertTrue(System.currentTimeMillis() - started < 2000)
        assertFalse(result is Mp4Error)
    }

    @Test fun stopsAtAChildBoxWhoseSizeIsBelow8() {
        val moov = box("moov", mvhd(0, 1000, 5000), u32(3), fourcc("trak"), ByteArray(40))
        assertEquals(5000L, info(concat(ftyp(), moov)).durationMs)
    }

    @Test fun readsAMoovWhoseSizeIs0ToTheEndOfTheFile() {
        val moov = concat(u32(0), fourcc("moov"), mvhd(1, 1000, 7777), udta(meta(listOf(ilstText("©nam", "Zero")))))
        val result = info(concat(ftyp(), moov))
        assertEquals(7777L, result.durationMs)
        assertEquals("Zero", result.title)
    }

    @Test fun skipsATopLevelBoxWithA64BitSizeBeforeMoov() {
        val free = largeBox("free", zeros(5000))
        val file = buildM4b(topLevelExtra = listOf(free), chapterTrack = threeChapters()).file
        assertEquals(THREE_EXPECTED, info(file).chapters)
    }
}

/**
 * test/helpers/mp4-writer.ts: builds synthetic MP4/M4B files for the tests: boxes, sample tables, chapter
 * tracks, Nero chapters and iTunes tags. No real audio: mdat holds filler. Id3Test borrows concat and the fake images.
 */
internal object Mp4Writer {
    fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var at = 0
        for (c in parts) {
            c.copyInto(out, at)
            at += c.size
        }
        return out
    }

    /** Bytes written as numbers, the old helpers' `readonly number[]`. */
    fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    fun u8(n: Int): ByteArray = bytes(n and 0xff)

    fun u16(n: Int): ByteArray = bytes((n ushr 8) and 0xff, n and 0xff)

    fun u24(n: Int): ByteArray = bytes((n ushr 16) and 0xff, (n ushr 8) and 0xff, n and 0xff)

    fun u32(n: Long): ByteArray =
        bytes(((n ushr 24) and 0xff).toInt(), ((n ushr 16) and 0xff).toInt(), ((n ushr 8) and 0xff).toInt(), (n and 0xff).toInt())

    fun u32(n: Int): ByteArray = u32(n.toLong())

    fun u64(n: Long): ByteArray = concat(u32(n ushr 32), u32(n and 0xffffffffL))

    fun zeros(length: Int): ByteArray = ByteArray(length)

    fun text(s: String): ByteArray = s.toByteArray(Charsets.UTF_8)

    /** A box type as four Latin-1 bytes ('©nam' gives A9 6E 61 6D). */
    fun fourcc(type: String): ByteArray {
        require(type.length == 4) { "Box type must be 4 characters: $type" }
        return ByteArray(4) { (type[it].code and 0xff).toByte() }
    }

    fun box(type: String, vararg payload: ByteArray): ByteArray {
        val body = concat(*payload)
        return concat(u32(8L + body.size), fourcc(type), body)
    }

    /** A box with size 1 and a 64-bit largesize. */
    fun largeBox(type: String, vararg payload: ByteArray): ByteArray {
        val body = concat(*payload)
        return concat(u32(1), fourcc(type), u64(16L + body.size), body)
    }

    fun fullBox(type: String, version: Int, flags: Int, vararg payload: ByteArray): ByteArray =
        box(type, u8(version), u24(flags), *payload)

    /** Filler that stands in for audio frames. */
    fun filler(length: Int): ByteArray = ByteArray(length) { ((it * 37 + 11) and 0xff).toByte() }

    /** Reads a big-endian u32 back, as the tests' DataView did. */
    fun readU32(bytes: ByteArray, at: Int): Long =
        ((bytes[at].toLong() and 0xff) shl 24) or ((bytes[at + 1].toLong() and 0xff) shl 16) or
            ((bytes[at + 2].toLong() and 0xff) shl 8) or (bytes[at + 3].toLong() and 0xff)

    // -----------------------------------------------------------------------
    // Movie and track boxes

    fun ftyp(major: String = "M4B "): ByteArray =
        box("ftyp", fourcc(major), u32(0x200), fourcc("M4B "), fourcc("M4A "), fourcc("mp42"), fourcc("isom"))

    private val MATRIX = concat(*listOf(0x10000L, 0L, 0L, 0L, 0x10000L, 0L, 0L, 0L, 0x40000000L).map { u32(it) }.toTypedArray())

    private fun times(version: Int, timescale: Long, duration: Long): ByteArray =
        if (version == 1) {
            concat(u64(0), u64(0), u32(timescale), u64(duration))
        } else {
            concat(u32(0), u32(0), u32(timescale), u32(duration))
        }

    fun mvhd(version: Int, timescale: Long, duration: Long, nextTrackId: Long = 3): ByteArray = fullBox(
        "mvhd",
        version,
        0,
        times(version, timescale, duration),
        u32(0x10000), // rate 1.0
        u16(0x100), // volume 1.0
        zeros(10),
        MATRIX,
        zeros(24),
        u32(nextTrackId),
    )

    fun tkhd(trackId: Long, duration: Long, version: Int = 0): ByteArray {
        val head = if (version == 1) {
            concat(u64(0), u64(0), u32(trackId), u32(0), u64(duration))
        } else {
            concat(u32(0), u32(0), u32(trackId), u32(0), u32(duration))
        }
        return fullBox("tkhd", version, 7, head, zeros(8), u16(0), u16(0), u16(0x100), u16(0), MATRIX, u32(0), u32(0))
    }

    fun mdhd(version: Int, timescale: Long, duration: Long): ByteArray =
        fullBox("mdhd", version, 0, times(version, timescale, duration), u16(0x55c4), u16(0))

    /** hdlr; `quickTime` fills pre_defined with the component type 'mhlr' as QuickTime files do. */
    fun hdlr(handler: String, name: String = "", quickTime: Boolean = false): ByteArray =
        fullBox("hdlr", 0, 0, if (quickTime) fourcc("mhlr") else u32(0), fourcc(handler), zeros(12), text(name), bytes(0))

    fun tref(refs: Map<String, List<Number>>): ByteArray =
        box("tref", *refs.map { (type, ids) -> box(type, *ids.map { u32(it.toLong()) }.toTypedArray()) }.toTypedArray())

    fun stsd(handler: String): ByteArray {
        val entry = when (handler) {
            "soun" -> box("mp4a", zeros(6), u16(1), zeros(8), u16(2), u16(16), zeros(4), u32(44100L * 65536))
            "vide" -> box("jpeg", zeros(6), u16(1), zeros(70))
            else -> box("text", zeros(6), u16(1), zeros(51))
        }
        return fullBox("stsd", 0, 0, u32(1), entry)
    }

    /** Entries of (count, delta). */
    fun stts(entries: List<Pair<Number, Number>>): ByteArray =
        fullBox("stts", 0, 0, u32(entries.size), *entries.flatMap { (c, d) -> listOf(u32(c.toLong()), u32(d.toLong())) }.toTypedArray())

    /** Entries of (firstChunk, samplesPerChunk). */
    fun stsc(entries: List<Pair<Number, Number>>): ByteArray = fullBox(
        "stsc",
        0,
        0,
        u32(entries.size),
        *entries.flatMap { (f, n) -> listOf(u32(f.toLong()), u32(n.toLong()), u32(1)) }.toTypedArray(),
    )

    fun stsz(sizes: List<Number>): ByteArray =
        fullBox("stsz", 0, 0, u32(0), u32(sizes.size), *sizes.map { u32(it.toLong()) }.toTypedArray())

    fun stszConstant(size: Long, count: Long): ByteArray = fullBox("stsz", 0, 0, u32(size), u32(count))

    fun stco(offsets: List<Number>): ByteArray =
        fullBox("stco", 0, 0, u32(offsets.size), *offsets.map { u32(it.toLong()) }.toTypedArray())

    fun co64(offsets: List<Number>): ByteArray =
        fullBox("co64", 0, 0, u32(offsets.size), *offsets.map { u64(it.toLong()) }.toTypedArray())

    fun trak(
        id: Long,
        handler: String,
        timescale: Long,
        duration: Long,
        stbl: List<ByteArray>,
        tref: Map<String, List<Number>>? = null,
        quickTimeHandler: Boolean = false,
        mdhdVersion: Int = 0,
    ): ByteArray {
        val mediaHeader = if (handler == "soun") fullBox("smhd", 0, 0, u16(0), u16(0)) else fullBox("nmhd", 0, 0)
        val dinf = box("dinf", fullBox("dref", 0, 0, u32(1), fullBox("url ", 0, 1)))
        return box(
            "trak",
            tkhd(id, duration),
            if (tref != null) this.tref(tref) else ByteArray(0),
            box(
                "mdia",
                mdhd(mdhdVersion, timescale, duration),
                hdlr(handler, "$handler handler", quickTimeHandler),
                box("minf", mediaHeader, dinf, box("stbl", stsd(handler), *stbl.toTypedArray())),
            ),
        )
    }

    // -----------------------------------------------------------------------
    // Chapters

    /**
     * A QuickTime text sample: a 16-bit length, the text, then optional atoms.
     * `encoding` is "utf8", "utf16be" or "utf16le"; `encd` appends the 'encd' atom ffmpeg writes after the text,
     * `styl` an empty 'styl' atom; `padTo` pads the sample with zeros to that total size.
     */
    fun textSample(title: String, encoding: String = "utf8", encd: Boolean = false, styl: Boolean = false, padTo: Int? = null): ByteArray {
        val encoded = if (encoding == "utf16be" || encoding == "utf16le") {
            val le = encoding == "utf16le"
            concat(
                if (le) bytes(0xff, 0xfe) else bytes(0xfe, 0xff),
                *title.map { c -> val u = c.code; if (le) bytes(u and 0xff, u ushr 8) else bytes(u ushr 8, u and 0xff) }.toTypedArray(),
            )
        } else {
            text(title)
        }
        val sample = concat(
            u16(encoded.size),
            encoded,
            if (encd) box("encd", u32(0x100)) else ByteArray(0),
            if (styl) box("styl", u16(0)) else ByteArray(0),
        )
        if (padTo == null) return sample
        require(padTo >= sample.size) { "padTo is smaller than the sample" }
        return concat(sample, zeros(padTo - sample.size))
    }

    /** A Nero chapter; `start` is in 100-nanosecond units. */
    data class NeroChapter(val title: String, val start: Long)

    /**
     * A Nero 'chpl' box. Version 1 with a u8 count has four reserved bytes before
     * the count (as ffmpeg writes it); version 1 with a u32 count has one reserved
     * byte (as mp4v2 writes it). Version 0 has the count straight after the flags.
     */
    fun chpl(version: Int, count: String, chapters: List<NeroChapter>): ByteArray {
        val n = chapters.size
        val head = if (version == 0) {
            if (count == "u8") u8(n) else u32(n)
        } else {
            if (count == "u8") concat(zeros(4), u8(n)) else concat(zeros(1), u32(n))
        }
        val entries = chapters.map { c ->
            val title = text(c.title)
            concat(u64(c.start), u8(title.size), title)
        }
        return fullBox("chpl", version, 0, head, *entries.toTypedArray())
    }

    // -----------------------------------------------------------------------
    // iTunes metadata

    fun dataBox(type: Int, value: ByteArray): ByteArray = box("data", u32(type), u32(0), value)

    /** An ilst text item such as '©nam'. */
    fun ilstText(key: String, value: String): ByteArray = box(key, dataBox(1, text(value)))

    fun ilstCover(type: Int, vararg images: ByteArray): ByteArray = box("covr", *images.map { dataBox(type, it) }.toTypedArray())

    /** udta/meta with an 'mdir' handler and the items; `plain` leaves out version and flags (QuickTime style). */
    fun meta(items: List<ByteArray>, plain: Boolean = false): ByteArray {
        val handler = fullBox("hdlr", 0, 0, u32(0), fourcc("mdir"), fourcc("appl"), zeros(8), bytes(0))
        val ilst = box("ilst", *items.toTypedArray())
        return if (plain) box("meta", handler, ilst) else fullBox("meta", 0, 0, handler, ilst)
    }

    fun udta(vararg children: ByteArray): ByteArray = box("udta", *children)

    // -----------------------------------------------------------------------
    // Whole files

    data class ChapterTrackSpec(
        /** Encoded text samples (see textSample), in presentation order. */
        val samples: List<ByteArray>,
        /** Each sample's duration in `timescale` units. */
        val durations: List<Long>,
        val timescale: Long,
        /** Samples per chunk; chunks are separated by filler in mdat. Default: one chunk. */
        val chunks: List<Int>? = null,
        val co64: Boolean = false,
        /** Write a constant stsz sample_size (all samples must be the same length). */
        val constantSize: Boolean = false,
        val handler: String = "text",
        val trackId: Long = 2,
        /** Replaces the computed chunk offsets (relative values are not adjusted). */
        val offsetsOverride: List<Long>? = null,
    )

    /** The movie header buildM4b writes. */
    data class Movie(val version: Int, val timescale: Long, val duration: Long)

    class BuiltM4b(
        val file: ByteArray,
        /** Where mdat's payload and moov start in the file. */
        val mdatPayloadStart: Int,
        val moovStart: Int,
        val moovSize: Int,
    )

    /** Splits sample indices into chunks of the given sizes. */
    private fun chunkGroups(count: Int, chunks: List<Int>?): List<List<Int>> {
        val sizes = chunks ?: listOf(count)
        val groups = ArrayList<List<Int>>()
        var next = 0
        for (size in sizes) {
            groups.add(List(size) { next + it })
            next += size
        }
        require(next == count) { "chunks must add up to the sample count" }
        return groups
    }

    /** Run-length stsc entries for the chunk sizes. */
    private fun stscRuns(chunks: List<List<Int>>): List<Pair<Number, Number>> {
        val runs = ArrayList<Pair<Int, Int>>()
        chunks.forEachIndexed { i, group -> if (runs.lastOrNull()?.second != group.size) runs.add(i + 1 to group.size) }
        return runs
    }

    private fun sttsRuns(durations: List<Long>): List<Pair<Number, Number>> {
        val runs = ArrayList<LongArray>()
        for (d in durations) {
            val last = runs.lastOrNull()
            if (last != null && last[1] == d) last[0]++ else runs.add(longArrayOf(1, d))
        }
        return runs.map { it[0] to it[1] }
    }

    private val DEFAULT_MOVIE = Movie(0, 1000, 3_600_000)

    /**
     * A complete M4B-like file: ftyp, mdat (filler and chapter samples) and moov, in either order.
     * `mvhd` null leaves the movie header out; `moovFirst` puts moov before mdat (the default is after, as many
     * encoders write it); `mdat64` and `moov64` give those a 64-bit largesize; `gap` is the filler before, between
     * and after the chapter chunks; `chapRefs` are the track ids in the audio track's tref 'chap' (default: the
     * chapter track's id); `udta` the children of moov/udta (chpl, meta); `topLevelExtra` boxes placed after ftyp.
     */
    fun buildM4b(
        mvhd: Movie? = DEFAULT_MOVIE,
        moovFirst: Boolean = false,
        mdat64: Boolean = false,
        moov64: Boolean = false,
        gap: Int = 1024,
        chapterTrack: ChapterTrackSpec? = null,
        chapRefs: List<Long>? = null,
        extraTracks: List<ByteArray> = emptyList(),
        udta: List<ByteArray>? = null,
        moovExtra: List<ByteArray> = emptyList(),
        topLevelExtra: List<ByteArray> = emptyList(),
    ): BuiltM4b {
        val ct = chapterTrack
        val chapterId = ct?.trackId ?: 2L
        val groups = if (ct != null) chunkGroups(ct.samples.size, ct.chunks) else emptyList()

        // mdat payload: filler, then each chunk followed by filler.
        val parts = arrayListOf(filler(gap))
        val chunkStarts = ArrayList<Int>()
        var rel = gap
        for (group in groups) {
            chunkStarts.add(rel)
            for (i in group) {
                val sample = ct?.samples?.get(i) ?: ByteArray(0)
                parts.add(sample)
                rel += sample.size
            }
            parts.add(filler(gap))
            rel += gap
        }
        val payload = concat(*parts.toTypedArray())

        val movie = mvhd
        val audioDuration = if (movie != null) Math.round(movie.duration.toDouble() / movie.timescale * 44100) else 44100L

        fun moovFor(payloadStart: Int): ByteArray {
            val traks = ArrayList<ByteArray>()
            val refs = chapRefs ?: (if (ct != null) listOf(chapterId) else emptyList())
            traks.add(
                trak(
                    id = 1,
                    handler = "soun",
                    timescale = 44100,
                    duration = audioDuration,
                    tref = if (refs.isNotEmpty()) mapOf("chap" to refs) else null,
                    stbl = listOf(stts(listOf(1 to audioDuration)), stsc(listOf(1 to 1)), stsz(listOf(gap)), stco(listOf(payloadStart))),
                ),
            )
            if (ct != null) {
                val offsets = ct.offsetsOverride ?: chunkStarts.map { payloadStart.toLong() + it }
                val first = ct.samples.firstOrNull()
                require(!ct.constantSize || ct.samples.all { it.size == first?.size }) { "constantSize needs samples of equal length" }
                val total = ct.durations.sum()
                traks.add(
                    trak(
                        id = chapterId,
                        handler = ct.handler,
                        quickTimeHandler = true,
                        timescale = ct.timescale,
                        duration = total,
                        stbl = listOf(
                            stts(sttsRuns(ct.durations)),
                            stsc(stscRuns(groups)),
                            if (ct.constantSize) stszConstant((first?.size ?: 0).toLong(), ct.samples.size.toLong()) else stsz(ct.samples.map { it.size }),
                            if (ct.co64) co64(offsets) else stco(offsets),
                        ),
                    ),
                )
            }
            val kids = listOf(if (movie != null) this.mvhd(movie.version, movie.timescale, movie.duration) else ByteArray(0)) +
                traks + extraTracks + moovExtra + listOf(if (udta != null) this.udta(*udta.toTypedArray()) else ByteArray(0))
            return if (moov64) largeBox("moov", *kids.toTypedArray()) else box("moov", *kids.toTypedArray())
        }

        val head = concat(ftyp(), *topLevelExtra.toTypedArray())
        val mdatHeader = if (mdat64) 16 else 8
        val mdat = if (mdat64) largeBox("mdat", payload) else box("mdat", payload)

        if (moovFirst) {
            val moovSize = moovFor(0).size
            val mdatPayloadStart = head.size + moovSize + mdatHeader
            val moov = moovFor(mdatPayloadStart)
            return BuiltM4b(concat(head, moov, mdat), mdatPayloadStart, head.size, moovSize)
        }
        val mdatPayloadStart = head.size + mdatHeader
        val moov = moovFor(mdatPayloadStart)
        return BuiltM4b(concat(head, mdat, moov), mdatPayloadStart, head.size + mdat.size, moov.size)
    }

    /** A minimal JPEG-looking image (SOI, filler, EOI). */
    fun fakeJpeg(length: Int = 64): ByteArray = concat(bytes(0xff, 0xd8, 0xff, 0xe0), filler(length - 6), bytes(0xff, 0xd9))

    /** A minimal PNG-looking image (signature, filler). */
    fun fakePng(length: Int = 64): ByteArray = concat(bytes(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a), filler(length - 8))

    /** The position of `needle` in `hay`, or -1. */
    fun indexOfBytes(hay: ByteArray, needle: ByteArray): Int {
        var i = 0
        outer@ while (i + needle.size <= hay.size) {
            for (k in needle.indices) {
                if (hay[i + k] != needle[k]) {
                    i++
                    continue@outer
                }
            }
            return i
        }
        return -1
    }
}
