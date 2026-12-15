package libri.app.screens.stats

import android.graphics.Bitmap
import android.net.Uri
import libri.app.platform.ShareProvider
import libri.app.shell.App
import java.io.File
import java.io.FileOutputStream

/**
 * A picture's file written to the share folder a moment after it shows, so Share only hands it over; writes go one at a
 * time. Boards are JPEG (a PNG of covers is several times slower and larger). Main thread, except where it says.
 */
class SharePrep(private val app: App, private val jpeg: Boolean) {
    class Prepared(val uri: Uri, val file: File, val name: String)

    private class Job(val bitmap: Bitmap, val name: String) {
        @Volatile var done: Prepared? = null
        var waiting = ArrayList<(Prepared?) -> Unit>()
        var started = false
    }

    private var job: Job? = null
    private var cancelTimer: (() -> Unit)? = null
    private val lock = Any()

    val type: String get() = if (jpeg) "image/jpeg" else "image/png"

    /** The picture shown now: written after [SETTLE_MS], so a quick run of changes writes once. */
    fun prepare(bitmap: Bitmap, name: String) {
        cancelTimer?.invoke()
        val shown = Job(bitmap, name)
        job = shown
        cancelTimer = app.threads.later(SETTLE_MS) { if (job === shown) start(shown) }
    }

    /** The file for this picture, made now if need be; `done` hears it, or null when it could not be written. */
    fun get(bitmap: Bitmap, name: String, done: (Prepared?) -> Unit) {
        cancelTimer?.invoke()
        var j = job
        if (j == null || j.bitmap !== bitmap || j.name != name) {
            j = Job(bitmap, name)
            job = j
        }
        j.done?.let { done(it); return }
        j.waiting += done
        start(j)
    }

    fun cancel() {
        cancelTimer?.invoke()
        job = null
    }

    private fun start(j: Job) {
        if (j.started) return
        j.started = true
        app.threads.background {
            val made = synchronized(lock) { write(j.bitmap, j.name) }
            app.threads.main {
                j.done = made
                // One that failed is not kept, so the next Share tries again.
                if (made == null) j.started = false
                val waiting = j.waiting
                j.waiting = ArrayList()
                for (w in waiting) w(made)
            }
        }
    }

    /** Writes the picture in the share folder, letting go of files there over an hour old. Background thread. */
    private fun write(bitmap: Bitmap, name: String): Prepared? {
        val folder = ShareProvider.folder(app)
        return try {
            folder.mkdirs()
            ShareProvider.tidy(app, name)
            val part = File(folder, "$name.part")
            val target = File(folder, name)
            val written = FileOutputStream(part).use {
                if (jpeg) bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it) else bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            if (!written || !part.renameTo(target)) { part.delete(); return null }
            Prepared(ShareProvider.uriFor(app, name), target, name)
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val SETTLE_MS = 300L
    }
}
