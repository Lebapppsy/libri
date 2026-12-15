package libri.engine.io

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Bytes that can be read at any position. The engine reads books only through this, so a book is never copied or unpacked. */
interface ByteSource : Closeable {
    val size: Long

    /** Reads up to `length` bytes at `position` into `into`; returns how many were read, 0 at the end. */
    fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int

    override fun close() {}
}

/** Exactly `length` bytes at `position`; a Damaged [BookError] when the source is shorter or cannot be read (its cause the IOException). */
fun ByteSource.bytes(position: Long, length: Int): ByteArray {
    if (position < 0 || length < 0 || position + length > size) throw BookError(BookError.Kind.Damaged, "read past the end of the file")
    val out = ByteArray(length)
    var done = 0
    while (done < length) {
        val n = try {
            read(position + done, out, done, length - done)
        } catch (e: IOException) {
            throw BookError(BookError.Kind.Damaged, "the file could not be read: $e").also { it.initCause(e) }
        }
        if (n <= 0) throw BookError(BookError.Kind.Damaged, "the file ended early")
        done += n
    }
    return out
}

class ArraySource(private val data: ByteArray) : ByteSource {
    override val size: Long get() = data.size.toLong()

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        if (position >= data.size) return 0
        val n = minOf(length, data.size - position.toInt())
        System.arraycopy(data, position.toInt(), into, offset, n)
        return n
    }
}

/** A channel the caller opened (on Android: from the file descriptor of a picked file). Closing this closes it. */
class ChannelSource(private val channel: FileChannel) : ByteSource {
    override val size: Long = channel.size()

    override fun read(position: Long, into: ByteArray, offset: Int, length: Int): Int {
        val n = channel.read(ByteBuffer.wrap(into, offset, length), position)
        return if (n < 0) 0 else n
    }

    /** The file's size now, not the [size] it had when opened; -1 when closed. A system call: off the main thread. */
    fun sizeNow(): Long = try { channel.size() } catch (e: IOException) { -1L }

    override fun close() = channel.close()

    companion object {
        fun of(file: File): ChannelSource = ChannelSource(RandomAccessFile(file, "r").channel)
    }
}
