package libri.app.platform

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets another app read one file the reader chose to share: from the app's `share` folder only, read only, and only to
 * the app the share sheet granted.
 */
class ShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw FileNotFoundException("read only")
        val file = fileOf(uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = uri.lastPathSegment?.let { typeOf(it) }

    /** Name and size, which is what a receiving app asks for. */
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val file = fileOf(uri) ?: return null
        val columns = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns, 1)
        cursor.addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) file.name else file.length() })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    /** The file for a URI: one plain name in the share folder, nothing that could lead out of it. */
    private fun fileOf(uri: Uri): File? {
        val context = context ?: return null
        val segments = uri.pathSegments
        if (segments.size != 1) return null
        val name = segments[0]
        if (!plain(name)) return null
        val file = File(folder(context), name)
        return if (file.isFile) file else null
    }

    companion object {
        /** The share folder: what is put there may be handed out, and nothing else. */
        fun folder(context: Context): File = File(context.filesDir, "share")

        /** The authority is the package name plus ".share", as the manifest names it, which differs between builds. */
        fun uriFor(context: Context, name: String): Uri {
            require(plain(name)) { "not a plain file name" }
            return Uri.Builder().scheme("content").authority("${context.packageName}.share").appendPath(name).build()
        }

        /**
         * Lets go of share-folder files older than an hour, `keep` aside: a newer one may still be in the hands of the app
         * it was shared to. Background thread.
         */
        fun tidy(context: Context, keep: String) {
            val before = System.currentTimeMillis() - KEEP_MS
            folder(context).listFiles()?.forEach { if (it.name != keep && it.lastModified() < before) it.delete() }
        }

        private const val KEEP_MS = 60 * 60 * 1000L

        /** The kind of a shared file, by its ending. */
        fun typeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "json" -> "application/json"
            "md" -> "text/markdown"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }

        private fun plain(name: String): Boolean = name.isNotEmpty() && !name.startsWith(".") && '/' !in name && '\\' !in name
    }
}
