package libri.core

import libri.core.audio.Landing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Where a decoded sample lands at 16 kHz. The sound is a ramp: the file's sample j has the value j, so an output
 * sample's value is its own place among the file's samples, and its time can be read off it.
 */
class LandingTest {
    private val out = 16_000

    /** The ramp's samples `first until last` handed over in buffers of `size` frames, each with its time in microseconds. */
    private fun feed(landing: Landing, rate: Int, first: Int, last: Int, size: Int = 1024, channels: Int = 1, value: (Int, Int) -> Int = { j, _ -> j }) {
        var j = first
        while (j < last) {
            val frames = minOf(size, last - j)
            val pcm = ShortArray(frames * channels + 7)
            for (f in 0 until frames) for (c in 0 until channels) pcm[f * channels + c] = value(j + f, c).toShort()
            landing.take(pcm, frames * channels, rate, channels, j * 1_000_000L / rate)
            j += frames
        }
    }

    /** Output sample k of a stretch from `fromS` stands at `fromS` * rate + k * rate / 16,000 among the file's. */
    private fun assertAtItsTime(into: ShortArray, from: Int, count: Int, fromS: Double, rate: Int, plus: Double = 0.0) {
        for (k in 0 until count) {
            val pos = fromS * rate + k * rate.toDouble() / out + plus
            assertTrue("sample $k: ${into[from + k]} for $pos", abs(into[from + k] - pos) <= 0.5 + 1e-6)
        }
    }

    @Test fun aRampAt44100ComesOutAtItsOwnTimes() {
        val into = ShortArray(12_000)
        val landing = Landing(into, 0, into.size, 0.0, out)
        feed(landing, 44_100, 0, 30_000)
        // Each one below the last decoded sample (29,999) has landed: k * 2.75625 < 29,999.
        assertEquals(10_884, landing.n)
        assertFalse(landing.full)
        assertAtItsTime(into, 0, landing.n, 0.0, 44_100)
        assertEquals(0, into[0].toInt())
        assertEquals(3, into[1].toInt())
        assertEquals(11_025, into[4_000].toInt())
        for (k in landing.n until into.size) assertEquals(0, into[k].toInt())
    }

    /** The decoding begins a twentieth of a second before the second asked for, as after a seek: what came before is not landed. */
    @Test fun aStretchFromInsideTheFile() {
        val into = ShortArray(5_000) { -1 }
        val landing = Landing(into, 1_000, 4_000, 0.25, out)
        feed(landing, 44_100, 8_820, 30_000, size = 1_000)
        assertTrue(landing.full)
        assertEquals(4_000, landing.n)
        assertAtItsTime(into, 1_000, 3_000, 0.25, 44_100)
        assertEquals(11_025, into[1_000].toInt())
        // Nothing before the stretch or after it is written.
        for (k in 0 until 1_000) assertEquals(-1, into[k].toInt())
        for (k in 4_000 until 5_000) assertEquals(-1, into[k].toInt())
    }

    @Test fun at48000() {
        val into = ShortArray(8_000)
        val landing = Landing(into, 0, into.size, 0.1, out)
        feed(landing, 48_000, 4_000, 30_000, size = 2_048)
        assertTrue(landing.full)
        assertAtItsTime(into, 0, into.size, 0.1, 48_000)
    }

    /** Sound already at 16 kHz lands as it is, each sample once the one after it has come: the last decoded one waits. */
    @Test fun at16000TheSamplesThemselves() {
        val into = ShortArray(3_000) { -1 }
        val landing = Landing(into, 0, into.size, 0.0, out)
        feed(landing, 16_000, 0, 2_000, size = 960)
        assertEquals(1_999, landing.n)
        for (k in 0 until 1_999) assertEquals(k, into[k].toInt())
    }

    @Test fun theChannelsAreAveraged() {
        val into = ShortArray(4_000)
        val landing = Landing(into, 0, into.size, 0.0, out)
        feed(landing, 44_100, 0, 12_000, channels = 2) { j, c -> if (c == 0) j - 100 else j + 101 }
        assertTrue(landing.full)
        assertAtItsTime(into, 0, into.size, 0.0, 44_100, plus = 0.5)
    }

    /** A buffer handed over twice, and one that begins inside the one before, add nothing. */
    @Test fun samplesSeenAlreadyAreLeftOut() {
        val once = ShortArray(4_000)
        feed(Landing(once, 0, once.size, 0.0, out), 44_100, 0, 12_000)
        val twice = ShortArray(4_000)
        val landing = Landing(twice, 0, twice.size, 0.0, out)
        feed(landing, 44_100, 0, 5_000)
        feed(landing, 44_100, 3_976, 5_000)
        feed(landing, 44_100, 4_500, 12_000)
        assertEquals(once.toList(), twice.toList())
    }

    /** A decoded sample missing (the buffers' times a sample apart): the line is drawn across it. */
    @Test fun aLineAcrossAMissingSample() {
        val into = ShortArray(8)
        val landing = Landing(into, 0, into.size, 0.0, 8)
        // At 8 frames a second in and out: samples 0 and 1, then 3 and 4 (2 is missing), values ten times their place.
        landing.take(shortArrayOf(0, 10), 2, 8, 1, 0)
        landing.take(shortArrayOf(30, 40), 2, 8, 1, 375_000)
        assertEquals(4, landing.n)
        assertEquals(listOf<Short>(0, 10, 20, 30), into.take(4))
    }

    /**
     * The decoding begins after the second asked for (a seek that landed late): the samples asked for before the first
     * decoded one all take that one's value, and from there on each is at its own time.
     */
    @Test fun aStartPastTheSecondAskedForIsHeldFlat() {
        val into = ShortArray(2_000)
        val landing = Landing(into, 0, into.size, 0.0, out)
        feed(landing, 44_100, 441, 8_000)
        assertTrue(landing.full)
        // 441 is 160 samples at 16 kHz: those before it are all 441.
        for (k in 0 until 160) assertEquals(441, into[k].toInt())
        for (k in 160 until 2_000) assertTrue("sample $k", abs(into[k] - k * 2.75625) <= 0.5 + 1e-6)
    }

    /** Values past a sample's range are held at its ends. */
    @Test fun heldWithinASamplesRange() {
        val into = ShortArray(4)
        val landing = Landing(into, 0, into.size, 0.0, 8)
        landing.take(shortArrayOf(32_767, 32_767, -32_768, -32_768, 0), 5, 8, 1, 0)
        assertEquals(listOf<Short>(32_767, 32_767, -32_768, -32_768), into.toList())
    }
}
