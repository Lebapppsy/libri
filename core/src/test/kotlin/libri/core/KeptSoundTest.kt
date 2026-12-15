package libri.core

import libri.core.sync.KeptSound
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * The sound kept on the disk: a read decodes only what is not kept yet, whether what it asks for touches, overlaps, lies
 * inside or stands apart from what is; and a read waiting while a long stretch is readied goes on with the first chunk.
 */
class KeptSoundTest {
    /** A sound of `samples` whose sample at `i` is `i`, kept in a file of its own; each decoding is told to `asked`. */
    private class Told(samples: Long) {
        val asked = ArrayList<String>()
        val file: File = File.createTempFile("kept-sound", ".pcm")
        val sound = KeptSound(samples, file, { false }) { from, count ->
            asked += "$from+$count"
            ShortArray(count) { (from + it).toShort() }
        }

        /** Reads [from, to), checks the samples, and gives the decodings it took. */
        fun read(from: Long, to: Long): List<String> {
            asked.clear()
            val got = sound.read(from, (to - from).toInt())
            assertArrayEquals("[$from, $to)", ShortArray((to - from).toInt()) { (from + it).toShort() }, got)
            return asked.toList()
        }
    }

    private fun told(samples: Long, test: (Told) -> Unit) {
        val t = Told(samples)
        try { test(t) } finally { t.sound.close {} }
        assertTrue("the kept sound is deleted", !t.file.exists())
    }

    @Test fun stretchesThatTouch() = told(1000) { t ->
        assertEquals(listOf("100+100"), t.read(100, 200))
        assertEquals(listOf("200+100"), t.read(200, 300))
        assertEquals(listOf("0+100"), t.read(0, 100))
        assertEquals(emptyList<String>(), t.read(0, 300))
        assertEquals(listOf("300+10"), t.read(250, 310))
    }

    @Test fun stretchesThatOverlap() = told(1000) { t ->
        assertEquals(listOf("100+100"), t.read(100, 200))
        assertEquals(listOf("200+50"), t.read(150, 250))
        assertEquals(listOf("50+50"), t.read(50, 150))
        assertEquals(emptyList<String>(), t.read(50, 250))
    }

    @Test fun stretchesInsideOneAnother() = told(1000) { t ->
        assertEquals(listOf("100+300"), t.read(100, 400))
        assertEquals(emptyList<String>(), t.read(200, 300))
        assertEquals(listOf("500+10"), t.read(500, 510))
        // Round one already kept: the gaps on each side, and nothing of what it holds.
        assertEquals(listOf("450+50", "510+90"), t.read(450, 600))
        assertEquals(emptyList<String>(), t.read(450, 600))
        assertEquals(listOf("400+50"), t.read(100, 600))
    }

    @Test fun stretchesThatStandApart() = told(1000) { t ->
        assertEquals(listOf("700+100"), t.read(700, 800))
        assertEquals(listOf("100+100"), t.read(100, 200))
        assertEquals(listOf("400+100"), t.read(400, 500))
        assertEquals(listOf("0+100", "200+200", "500+200", "800+100"), t.read(0, 900))
        assertEquals(emptyList<String>(), t.read(0, 900))
        // Past the end: fewer samples, and nothing decoded for them.
        assertEquals(listOf("900+100"), t.read(900, 1000))
        assertEquals(0, t.sound.read(1000, 50).size)
    }

    @Test(timeout = 120_000) fun aReadWaitingForTheFirstChunkGoesOnWithIt() {
        val chunks = 10
        val decoded = AtomicInteger()
        val began = CountDownLatch(1)
        val readWaits = CountDownLatch(1)
        val file = File.createTempFile("kept-sound", ".pcm")
        val sound = KeptSound(chunks * KeptSound.CHUNK, file, { false }) { from, count ->
            if (from == 0L) { began.countDown(); readWaits.await() }
            Thread.sleep(SLOW_MS)
            ShortArray(count).also { decoded.incrementAndGet() }
        }
        try {
            sound.prepare(0, chunks * KeptSound.CHUNK)
            began.await()
            // The readying holds the first chunk; the search now wants that chunk's first second.
            var decodedWhenRead = -1
            var readMs = -1L
            val reader = Thread {
                val start = System.nanoTime()
                sound.read(0, 16000)
                decodedWhenRead = decoded.get()
                readMs = (System.nanoTime() - start) / 1_000_000
            }.apply { start() }
            while (reader.state != Thread.State.WAITING) Thread.yield()
            readWaits.countDown()
            reader.join()
            assertTrue("the read came after $decodedWhenRead chunks of $chunks, in $readMs ms", decodedWhenRead in 1..2)
        } finally {
            sound.close {}
        }
    }

    private companion object {
        /** How long the slow decoder takes for a chunk. */
        const val SLOW_MS = 100L
    }
}
