package libri.core

import libri.core.sync.VoiceQueue
import libri.core.sync.VoiceStopped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/** The voice's queue: what the search waits for comes first, what it told ahead is read once, a dead voice is noticed. */
class VoiceQueueTest {
    private fun sentences(n: Int) = List(n) { "sentence $it" }

    @Test(timeout = 20_000) fun fortyToldAheadAndAskedInOrderAreReadForty() {
        val read = AtomicInteger()
        val q = VoiceQueue({ Thread.sleep(2); read.incrementAndGet(); ShortArray(1) })
        val all = sentences(40)
        q.ahead(all)
        for (s in all) assertEquals(1, q.read(s).size)
        q.close(5_000)
        assertEquals(40, read.get())
        assertEquals(40, q.spoken)
    }

    @Test(timeout = 20_000) fun aSentenceWaitedForComesBeforeThoseToldAhead() {
        val order = Collections.synchronizedList(ArrayList<String>())
        val began = CountDownLatch(1)
        val go = CountDownLatch(1)
        val q = VoiceQueue({ s -> order += s; began.countDown(); go.await(); ShortArray(1) })
        q.ahead(listOf("a", "b", "c", "d"))
        began.await()
        // "a" is being read; the search now waits for "d".
        val waiter = Thread { q.read("d") }.apply { start() }
        while (waiter.state != Thread.State.WAITING) Thread.yield()
        go.countDown()
        waiter.join()
        q.read("b")
        q.read("c")
        q.close(5_000)
        assertEquals(listOf("a", "d", "b", "c"), order.toList())
    }

    @Test(timeout = 20_000) fun aReadOfTheSentenceBeingReadWaitsForThatReading() {
        val read = AtomicInteger()
        val began = CountDownLatch(1)
        val go = CountDownLatch(1)
        val q = VoiceQueue({ read.incrementAndGet(); began.countDown(); go.await(); ShortArray(3) })
        q.ahead(listOf("a"))
        began.await()
        val got = arrayOfNulls<ShortArray>(1)
        val waiter = Thread { got[0] = q.read("a") }.apply { start() }
        while (waiter.state != Thread.State.WAITING) Thread.yield()
        go.countDown()
        waiter.join()
        q.close(5_000)
        assertEquals(3, got[0]!!.size)
        assertEquals(1, read.get())
    }

    @Test(timeout = 20_000) fun threeFailuresInARowAndTheVoiceHasStopped() {
        val q = VoiceQueue({ null })
        assertEquals(0, q.read("a").size)
        assertEquals(0, q.read("b").size)
        try { q.read("c"); fail("the voice was not taken to have stopped") } catch (e: VoiceStopped) { /* as it should */ }
        q.close(5_000)
        assertTrue(q.failed >= 3)
    }

    @Test(timeout = 20_000) fun aSentenceReadBetweenFailuresStartsTheCountAgain() {
        val q = VoiceQueue({ s -> if (s.startsWith("bad")) null else ShortArray(if (s == "blank") 0 else 2) })
        for (s in listOf("bad 1", "bad 2", "good", "bad 3", "bad 4", "blank", "bad 5")) q.read(s)
        q.close(5_000)
        assertEquals(5, q.failed)
        assertEquals(1, q.empty)
    }

    @Test(timeout = 20_000) fun stoppedItGivesNothing() {
        val q = VoiceQueue({ ShortArray(1) })
        q.stop()
        assertEquals(0, q.read("a").size)
        q.close(5_000)
    }
}
