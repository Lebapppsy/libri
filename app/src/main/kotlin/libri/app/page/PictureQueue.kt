package libri.app.page

import android.graphics.Bitmap
import libri.app.shell.Threads

/**
 * PicturePages' picture requests by key: one waiting or running is not made twice, and each maker's turn ([work]) takes
 * the highest-priority one waiting then and hands the bitmap back on the main thread. State is under [waiting]'s lock.
 */
internal class PictureQueue(private val tiles: TileCache, private val threads: Threads, private val work: (Runnable) -> Unit) {
    class Job(@JvmField val key: Long, @JvmField val priority: Int, @JvmField val make: () -> Bitmap?, @JvmField val done: (Bitmap?) -> Unit)

    private val waiting = HashMap<Long, Job>()
    private val running = HashSet<Long>()
    /** The book closed: nothing more is made or handed back. Also read off the lock (the strip asks it). */
    @Volatile var closed = false
        private set

    fun queue(job: Job) {
        synchronized(waiting) {
            if (job.key in running) return
            val there = waiting[job.key]
            if (there != null && there.priority <= job.priority) return
            waiting[job.key] = job
        }
        work(Runnable { runBest() })
    }

    private fun runBest() {
        val job = synchronized(waiting) {
            if (closed) return
            val best = waiting.values.minByOrNull { it.priority } ?: return
            waiting.remove(best.key)
            running += best.key
            best
        }
        val bitmap = try { job.make() } catch (e: Exception) { null } catch (e: OutOfMemoryError) { tiles.clear(); null }
        bitmap?.prepareToDraw()
        threads.main {
            synchronized(waiting) { running -= job.key }
            if (!closed) job.done(bitmap)
        }
    }

    fun clear() {
        synchronized(waiting) { waiting.clear() }
    }

    fun close() {
        synchronized(waiting) { closed = true; waiting.clear() }
    }
}
