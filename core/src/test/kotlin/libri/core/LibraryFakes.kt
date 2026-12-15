package libri.core

import libri.core.library.WhenIdle
import libri.core.library.coverFile
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.reader.Timers
import libri.core.util.Hash
import java.io.File
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.NonWritableChannelException
import java.nio.channels.ReadableByteChannel
import java.nio.channels.WritableByteChannel
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Files for the library's tests: book files are bytes in memory by URI, folders list URIs, and the app's own folders
 * are real folders under `root` (covers, backup). `coversIn` puts the covers elsewhere: a phone whose database and covers
 * were lost while the backup stayed.
 */
class FakeLibraryFiles(
    val root: File,
    content: Map<String, ByteArray> = emptyMap(),
    folders: Map<String, List<String>> = emptyMap(),
    private val coversIn: File? = null,
) : Files {
    val content: MutableMap<String, ByteArray> = ConcurrentHashMap(content)
    val folders: MutableMap<String, List<String>> = ConcurrentHashMap(folders)
    val forgotten: MutableList<String> = Collections.synchronizedList(ArrayList())
    /** Every read made through a channel this opened: its start and end. */
    val reads: MutableList<LongArray> = Collections.synchronizedList(ArrayList())

    fun ref(uri: String): FileRef = FileRef(Hash.of(uri), uri, uri.substringAfterLast('/'), (content[uri]?.size ?: 0).toLong(), "", 0)

    /** The same app files with the covers in another folder. */
    fun withCoversIn(folder: File) = FakeLibraryFiles(root, content, folders, folder)

    /** An app file by its path ("backup/library.json"). */
    fun appFile(path: String) = File(root, path)

    override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) = done(emptyList())
    override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) = done(null)
    override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> = (folders[folder.uri] ?: emptyList()).map { ref(it) }
    override fun open(uri: String): FileChannel? = content[uri]?.let { BytesChannel(it, reads) }
    override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { uris[it] in content || uris[it] in folders }
    override fun forget(uri: String) {
        forgotten.add(uri)
    }
    override fun delete(uri: String): Boolean = content.remove(uri) != null
    override fun appFolder(kind: String): File = (if (kind == "covers" && coversIn != null) coversIn else File(root, kind)).also { it.mkdirs() }
    override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) = done(false)
    override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean = false
    override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> = emptyList()
    override fun share(files: List<File>, mime: String) {}
}

/** Puts a cover where the library keeps it. */
fun putCover(files: Files, key: String, picture: ByteArray) {
    coverFile(files, key).writeBytes(picture)
}

/** A file in memory as a channel, counting what is read of it. */
class BytesChannel(private val data: ByteArray, private val reads: MutableList<LongArray>) : FileChannel() {
    private var at = 0L

    override fun read(dst: ByteBuffer, position: Long): Int {
        if (position >= data.size) return -1
        val n = minOf(dst.remaining().toLong(), data.size - position).toInt()
        reads.add(longArrayOf(position, position + n))
        dst.put(data, position.toInt(), n)
        return n
    }

    override fun read(dst: ByteBuffer): Int = read(dst, at).also { if (it > 0) at += it }
    override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int): Long = throw UnsupportedOperationException()
    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
    override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int): Long = throw NonWritableChannelException()
    override fun write(src: ByteBuffer, position: Long): Int = throw NonWritableChannelException()
    override fun position(): Long = at
    override fun position(newPosition: Long): FileChannel = also { at = newPosition }
    override fun size(): Long = data.size.toLong()
    override fun truncate(size: Long): FileChannel = throw NonWritableChannelException()
    override fun force(metaData: Boolean) {}
    override fun transferTo(position: Long, count: Long, target: WritableByteChannel): Long = throw UnsupportedOperationException()
    override fun transferFrom(src: ReadableByteChannel, position: Long, count: Long): Long = throw NonWritableChannelException()
    override fun map(mode: MapMode, position: Long, size: Long): MappedByteBuffer = throw UnsupportedOperationException()
    override fun lock(position: Long, size: Long, shared: Boolean): FileLock = throw UnsupportedOperationException()
    override fun tryLock(position: Long, size: Long, shared: Boolean): FileLock = throw UnsupportedOperationException()
    override fun implCloseChannel() {}
}

/** Timers on a clock the test moves (as the old tests' fake timers). */
class ManualTimers(@Volatile var clock: Long = 0) : Timers {
    private class Due(val id: Int, val at: Long, val callback: () -> Unit)

    private val due = ArrayList<Due>()
    private var nextId = 1

    @Synchronized
    override fun setTimeout(callback: () -> Unit, ms: Long): Int {
        val id = nextId++
        due.add(Due(id, clock + ms, callback))
        return id
    }

    @Synchronized
    override fun clearTimeout(id: Int) {
        due.removeAll { it.id == id }
    }

    /** Moves the clock on by `ms`, running each timer that comes due on the way, in order, here. */
    fun advance(ms: Long) {
        val until = clock + ms
        while (true) {
            val next = synchronized(this) {
                due.filter { it.at <= until }.minWithOrNull(compareBy<Due>({ it.at }, { it.id }))?.also {
                    due.remove(it)
                    clock = it.at
                }
            } ?: break
            next.callback()
        }
        clock = until
    }
}

/** Idle moments that come only when the test gives them, one at a time. */
class ManualIdle {
    val waiting: MutableList<() -> Unit> = Collections.synchronizedList(ArrayList())
    val idle: WhenIdle = { run -> waiting.add(run); { waiting.remove(run) } }

    /** The first idle moment asked for, taken off the list, once there is one; null once `writer` has ended without one. */
    fun next(writer: Thread): (() -> Unit)? {
        val until = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < until) {
            synchronized(waiting) { if (waiting.isNotEmpty()) return waiting.removeAt(0) }
            if (!writer.isAlive) return synchronized(waiting) { if (waiting.isNotEmpty()) waiting.removeAt(0) else null }
            Thread.sleep(1)
        }
        throw AssertionError("no idle moment was asked for")
    }

    /** Waits until `count` idle moments are being waited for. */
    fun awaitWaiting(count: Int) {
        val until = System.nanoTime() + 10_000_000_000L
        while (waiting.size < count) {
            if (System.nanoTime() > until) throw AssertionError("no idle moment was asked for")
            Thread.sleep(1)
        }
    }
}
