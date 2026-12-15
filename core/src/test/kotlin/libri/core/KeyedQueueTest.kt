package libri.core

import libri.core.util.keyedQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The old app had no test of keyed-queue.ts; these check that its promise chain became blocking calls that keep its rule. */
class KeyedQueueTest {
    @Test fun runsOneChangeAtATimeForEachKeyAndOtherKeysAlongside() {
        val queue = keyedQueue()
        val running = AtomicInteger()
        val most = AtomicInteger()
        val otherKeyRan = CountDownLatch(1)
        val threads = (1..8).map {
            Thread {
                queue("book") {
                    most.accumulateAndGet(running.incrementAndGet()) { a, b -> maxOf(a, b) }
                    Thread.sleep(5)
                    running.decrementAndGet()
                }
            }
        }
        threads.forEach { it.start() }
        // Another key does not wait for "book".
        Thread { queue("other") { otherKeyRan.countDown() } }.start()
        assertTrue(otherKeyRan.await(2, TimeUnit.SECONDS))
        threads.forEach { it.join() }
        assertEquals(1, most.get())
    }

    @Test fun runsTheNextChangeAfterOneThatFailedAndHandsBackEachResult() {
        val queue = keyedQueue()
        val order = Collections.synchronizedList(ArrayList<String>())
        try {
            queue("k") { order.add("first"); error("broken") }
            fail("the failure did not come back")
        } catch (e: IllegalStateException) {
            assertEquals("broken", e.message)
        }
        assertEquals(42, queue("k") { order.add("second"); 42 })
        assertEquals(listOf("first", "second"), order)
    }
}
