package libri.app.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import java.nio.ByteBuffer

/**
 * What an audio file says of itself through the phone's MediaMetadataRetriever, for what core's readers (Id3, Mp4) do
 * not give: each file's length, and the picture inside a FLAC or Ogg file; or a picture beside a folder audiobook's
 * files. Every call blocks: never on the main thread.
 */
class AudioFacts(private val context: Context, private val files: Files) {
    /** A file's length in ms, or -1 when the phone cannot say. */
    fun durationOf(uri: String): Long = retrieve(uri) { r ->
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
    } ?: -1L

    /** The picture inside a file, or null. */
    fun pictureOf(file: FileRef): ByteArray? = retrieve(file.uri) { it.embeddedPicture }

    /**
     * A picture beside a folder audiobook's files: in its own folder (`dir`, "" for the picked folder's top), the one named
     * cover, folder or front, else the only picture there. Null when there is none.
     */
    fun pictureNear(folder: FolderRef, dir: String): ByteArray? {
        val pictures = files.scan(folder, PICTURE_TYPES).filter { parentOf(it.path ?: it.name) == dir }
        if (pictures.isEmpty()) return null
        val named = pictures.firstOrNull { p -> p.name.substringBeforeLast('.').lowercase() in PICTURE_NAMES }
        val chosen = named ?: pictures.singleOrNull() ?: return null
        return files.open(chosen.uri)?.use { channel ->
            val size = channel.size()
            if (size <= 0 || size > MAX_PICTURE_BYTES) return@use null
            val buffer = ByteBuffer.allocate(size.toInt())
            while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
            buffer.array()
        }
    }

    private fun parentOf(path: String): String {
        val slash = path.lastIndexOf('/')
        return if (slash > 0) path.substring(0, slash) else ""
    }

    private fun <T> retrieve(uri: String, read: (MediaMetadataRetriever) -> T?): T? {
        val r = MediaMetadataRetriever()
        return try {
            val parsed = Uri.parse(uri)
            if (parsed.scheme == "file") r.setDataSource(parsed.path) else r.setDataSource(context, parsed)
            read(r)
        } catch (e: Exception) {
            null
        } finally {
            // A release that throws (it is declared to) must not turn the answer into a failure.
            runCatching { r.release() }
        }
    }

    private companion object {
        val PICTURE_TYPES = listOf("jpg", "jpeg", "png", "webp")
        val PICTURE_NAMES = setOf("cover", "folder", "front", "albumart", "albumartlarge")
        const val MAX_PICTURE_BYTES = 16L * 1024 * 1024
    }
}
