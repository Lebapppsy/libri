package libri.app.audio

import java.io.File
import java.util.TreeMap
import libri.app.platform.AudioDecode
import libri.core.model.AudioTrack
import libri.core.sync.KeptSound
import libri.core.sync.SyncSound
import libri.core.sync.Timeline

/**
 * The search's sound for reading and listening at one place: an audiobook's files as one timeline at 16 kHz mono, each
 * file as long as its record says (what a file gives short of that is silence). A stretch across two files is decoded
 * from both and joined, in [PIECES] side by side. Throws [AudioDecode.NoSound] for a file with no sound. Never on the
 * main thread; `stop` ends a stretch early; [close] when done. What has been decoded is kept in `keep` by core's
 * [KeptSound], which also readies a stretch ahead ([prepare]).
 */
class AudiobookSound(
    private val decoder: AudioDecode,
    private val tracks: List<AudioTrack>,
    keep: File?,
    private val stop: () -> Boolean,
) : SyncSound {
    /** The files end to end (core's Timeline); a length not known counts as nothing here, and pairing measures it first. */
    private val timeline = Timeline(tracks.map { it.durationMs })

    /** Where each file begins on the timeline, in samples; the last, the whole's length. */
    private val begins = LongArray(tracks.size + 1) { timeline.beginSample(it) }

    override val samples: Long = timeline.samples

    /** What a file gave the search, for the Sync log. */
    class Heard(val file: Int, val mime: String, val rate: Int, val channels: Int, val media3: Boolean, val askedS: Double, val givenS: Double, val seekMs: Long)

    private val heard = TreeMap<Int, Heard>()

    /** Each file read so far, by its place on the timeline. */
    fun heard(): List<Heard> = synchronized(heard) { heard.values.toList() }

    private fun noteHeard(k: Int, want: Int, part: AudioDecode.Part) = synchronized(heard) {
        val was = heard[k]
        heard[k] = Heard(k, part.mime, part.sampleRate, part.channels, part.media3, (was?.askedS ?: 0.0) + want / 16000.0,
            (was?.givenS ?: 0.0) + part.samples / 16000.0, maxOf(was?.seekMs ?: 0L, part.seekMs))
    }

    private val kept = KeptSound(samples, keep, stop, ::decoded)

    override fun prepare(from: Long, to: Long) = kept.prepare(from, to)

    override fun read(from: Long, count: Int): ShortArray = kept.read(from, count)

    /** `count` samples from `from`, decoded now. */
    private fun decoded(from: Long, count: Int): ShortArray {
        val out = ShortArray(count)
        var at = from
        var n = 0
        var k = timeline.fileAt(from)
        while (n < count && k < tracks.size) {
            val want = minOf((count - n).toLong(), begins[k + 1] - at).toInt()
            if (want > 0) {
                noteHeard(k, want, decoder.decode(tracks[k].uri, (at - begins[k]) / 16000.0, out, n, n + want, PIECES, stop))
                n += want
                at += want
            }
            k++
        }
        return out.copyOf(n)
    }

    /** Lets go of what the decoding keeps open between stretches, and of the sound kept. */
    fun close() = kept.close { decoder.close() }

    /** Whether the timeline's first file can be read for sound at all: the check pairing makes before anything else. */
    fun check() {
        if (tracks.isEmpty() || samples <= 0) throw AudioDecode.NoSound(0)
        decoder.decode(tracks[0].uri, 0.0, ShortArray(1600), 0, pieces = 1, stop = stop)
    }

    private companion object {
        /** Pieces decoded side by side for each stretch. */
        const val PIECES = 4
    }
}
