package libri.app.shared

import libri.app.kit.Confirm
import libri.app.kit.Strings
import libri.app.shell.App
import libri.app.shell.CrashLog
import libri.app.shell.MainActivity
import libri.app.shell.Threads
import libri.core.library.FoundBackup
import libri.core.library.NewerLibraryFile
import libri.core.library.exportLibraryTo
import libri.core.library.findFolderBackup
import libri.core.library.folderBackupWritten
import libri.core.library.importLibrary
import libri.core.library.writeFolderBackup
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.platform.Storage
import libri.core.reader.Timers
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The library as one file, out and in: an export, a library file read in over this one (Libri then starts again), the
 * automatic copy into the first book folder, and the offer to bring a library back from a folder that holds one. The
 * records are read and written on the database thread.
 */
object Backups {
    /** How long the "records imported" message shows before Libri starts again. */
    private const val RESTART_MS = 900L

    /** A library file is a few megabytes at most; anything far larger is not one. */
    private const val MAX_BYTES = 256L * 1024 * 1024

    /** The whole library written to the app's exports folder, named by today; `done` gets the file, or null when it could not be written. */
    fun export(host: MainActivity, done: (File?) -> Unit) {
        val app = host.app
        app.threads.load({
            runCatching {
                val folder = app.platform.files.appFolder("exports")
                writeExport(folder, Date()) { exportLibraryTo(app.platform.storage, app.platform.files, it) }
            }.getOrNull()
        }, done = done)
    }

    /**
     * The export of day `now` written into `folder` by `write`: the exports before it deleted first, and a file cut short
     * by a failure deleted before the failure goes on.
     */
    internal fun writeExport(folder: File, now: Date, write: (OutputStream) -> Unit): File {
        val name = Strings.Settings.exportName(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now))
        // Only the newest export is kept in the app: it is the reader's once saved or shared.
        folder.listFiles()?.forEach { it.delete() }
        // Written as it is made, a cover at a time, not held whole in memory first.
        val file = File(folder, name)
        try {
            FileOutputStream(file).use { write(it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return file
    }

    /** A picked file's bytes whole, or null where it cannot be read. Off the main thread. */
    fun read(host: MainActivity, ref: FileRef): ByteArray? = try {
        host.app.platform.files.open(ref.uri)?.use { c ->
            val size = c.size()
            if (size <= 0 || size > MAX_BYTES) return@use null
            val buffer = ByteBuffer.allocate(size.toInt())
            while (buffer.hasRemaining() && c.read(buffer) >= 0) Unit
            buffer.array()
        }
    } catch (e: Exception) {
        null
    }

    /** Brings a library file in over this one, says the count and starts again; a file that is not a library says so. */
    fun importAndRestart(host: MainActivity, bytes: ByteArray, said: (Int) -> String = Strings.Settings::imported) {
        val app = host.app
        app.threads.load({ runCatching { app.withStatsHeld { importLibrary(app.platform.storage, app.platform.files, bytes) } } }) { result ->
            result.onSuccess { count ->
                host.toast(said(count))
                app.threads.later(RESTART_MS) { app.restart() }
            }.onFailure { e -> host.toast(if (e is NewerLibraryFile) Strings.Settings.NEWER_LIBRARY else libri.app.shell.said(e, Strings.Errors.DAMAGED)) }
        }
    }

    /**
     * A folder holding Libri's automatic backup offers to bring it all back while this install has written no backup of
     * its own, books on the shelf or not (a book picked first after a reinstall must not hide the offer). `next` gets
     * true when the library is coming back, false otherwise (adding the folder goes on).
     */
    fun offerFolderBackup(host: MainActivity, folder: FolderRef, next: (Boolean) -> Unit) {
        val app = host.app
        app.threads.load({
            runCatching {
                val hasShelf = app.library.books().isNotEmpty() || app.audiobooks.list().isNotEmpty()
                folderBackupToOffer(app.platform.storage, app.platform.files, folder, hasShelf)
            }.getOrNull()
        }) { found: Pair<FoundBackup, Boolean>? ->
            if (found == null) return@load next(false)
            val day = SimpleDateFormat("d MMMM yyyy", Locale.UK).format(Date(found.first.savedAt))
            val w = Strings.Settings
            Confirm(host, "${w.BRING_BACK}\n\n${w.bringBackText(day, found.second)}", w.BRING_BACK_YES, w.CANCEL).show { yes ->
                if (!yes) return@show next(false)
                next(true)
                importAndRestart(host, found.first.bytes, Strings.Settings::broughtBack)
            }
        }
    }

    /**
     * The backup [offerFolderBackup] offers from `folder`, with whether books or audiobooks are on the shelf (`hasShelf`);
     * null when there is none, or when this install has written a backup of its own and has a shelf. Database thread.
     */
    internal fun folderBackupToOffer(storage: Storage, files: Files, folder: FolderRef, hasShelf: Boolean): Pair<FoundBackup, Boolean>? =
        if (hasShelf && folderBackupWritten(storage)) null else findFolderBackup(files, folder)?.let { Pair(it, hasShelf) }

    /** The automatic copy into the first book folder that takes it, at most every six hours (FolderBackup.kt). Database thread. */
    fun toFolder(app: App) {
        try {
            writeFolderBackup(app.platform.files, app.platform.storage, app.library.folders().map { it.folder }, note = { CrashLog.step(it) })
        } catch (e: Exception) {
            app.backupFailed(e)
        }
    }
}

/** Timers for the library's own backup: the wait on the main thread, the write on the database thread. */
internal class StoreTimers(private val threads: Threads) : Timers {
    private val waiting = HashMap<Int, () -> Unit>()
    private var next = 0

    override fun setTimeout(callback: () -> Unit, ms: Long): Int = synchronized(waiting) {
        val id = ++next
        waiting[id] = threads.later(ms) {
            synchronized(waiting) { waiting.remove(id) }
            threads.store { callback() }
        }
        id
    }

    override fun clearTimeout(id: Int) {
        synchronized(waiting) { waiting.remove(id) }?.invoke()
    }
}
