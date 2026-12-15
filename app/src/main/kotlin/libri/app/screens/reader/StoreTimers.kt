package libri.app.screens.reader

import libri.app.shell.App
import libri.core.reader.Timers

/** Timers for a book's position saver: the wait on the main thread, the save on the database thread. */
internal class StoreTimers(private val app: App) : Timers {
    private val waiting = HashMap<Int, () -> Unit>()
    private var next = 0

    override fun setTimeout(callback: () -> Unit, ms: Long): Int = synchronized(waiting) {
        val id = ++next
        waiting[id] = app.threads.later(ms) {
            synchronized(waiting) { waiting.remove(id) }
            app.threads.store { callback() }
        }
        id
    }

    override fun clearTimeout(id: Int) {
        synchronized(waiting) { waiting.remove(id) }?.invoke()
    }
}
