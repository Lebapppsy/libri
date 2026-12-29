package libri.app.platform

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import libri.app.kit.Strings
import libri.app.shell.MainActivity
import libri.app.shell.Threads
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.util.Hash
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.Locale

/**
 * Files through Android's Storage Access Framework: the system picker, DocumentsContract queries for folder scans, and
 * lasting permissions. Books are read in place through a seekable descriptor, nothing copied. A scan asks one folder's
 * children per query and walks the tree itself, far faster than DocumentFile (an AndroidX library the project does not
 * take). `context` is the application, so scans and reads work with no activity; `activity` only shows the pickers.
 * `root` is the app's files folder: [appFolder] makes folders in it, and `app://<path>` files are under it.
 */
class AndroidFiles(
    private val context: Context,
    private val threads: Threads,
    private val activity: () -> MainActivity?,
    private val root: File,
) : Files {
    private val resolver: ContentResolver get() = context.contentResolver

    /** The picks are kept and described on a background thread; `done` runs on the main thread. */
    override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            if (mimeTypes.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            addFlags(GRANTS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        showPicker(intent, { done(emptyList()) }) { data ->
            val uris = ArrayList<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
            } else {
                data.data?.let { uris.add(it) }
            }
            threads.background {
                // A pick the provider cannot describe is left out.
                val files = uris.mapNotNull { uri -> keep(uri); describe(uri) }
                threads.main { done(files) }
            }
        }
    }

    override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(GRANTS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        // Opened at the folder to give access to again; an address that no longer names a tree is passed over.
        if (startAt != null) runCatching {
            val tree = Uri.parse(startAt)
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
        }
        showPicker(intent, { done(null) }) { data ->
            val tree = data.data
            if (tree == null) {
                done(null)
            } else {
                threads.background {
                    keep(tree)
                    val uri = tree.toString()
                    val folder = FolderRef(Hash.of(uri), uri, folderName(tree))
                    threads.main { done(folder) }
                }
            }
        }
    }

    /**
     * One query per folder, at most 16 deep. Hidden entries and KOReader's `.sdr` folders are passed over (never books,
     * each a slow query). A folder that is not there or not a picked one throws IOException, never an empty list, so the
     * library does not take its books for deleted.
     */
    override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> {
        val keep = extensions.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val out = ArrayList<FileRef>()
        try {
            val tree = Uri.parse(folder.uri)
            if (tree.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("not a folder this app can read: ${folder.uri}")
            scanTree(tree, DocumentsContract.getTreeDocumentId(tree), "", keep, out, 0)
        } catch (e: RuntimeException) {
            // SecurityException (the permission is gone), IllegalArgumentException (not a folder's URI) and the like.
            throw IOException("the folder could not be read: ${folder.uri}", e)
        }
        return out
    }

    /**
     * A picked file through its descriptor; a `file://` or `app://` file directly. A provider that hands over a pipe,
     * which cannot be read at a position, is copied once into the cache. Null on any failure.
     */
    override fun open(uri: String): FileChannel? = try {
        when {
            uri.startsWith(APP) -> appFile(uri.substring(APP.length))?.let { FileInputStream(it).channel }
            uri.startsWith("file:") -> Uri.parse(uri).path?.let { FileInputStream(it).channel }
            uri.startsWith("content:") -> resolver.openFileDescriptor(Uri.parse(uri), "r")?.let { seekable(it) }
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { readable(uris[it]) }

    override fun keptGrants(): Int = try { resolver.persistedUriPermissions.size } catch (e: Exception) { 0 }

    override fun forget(uri: String) {
        // A picture's book (PictureBooks) is Libri's own file, in a folder of its own: nothing else has it.
        if (uri.startsWith(PICTURES)) { appFile(uri.substring(APP.length))?.parentFile?.deleteRecursively(); return }
        if (!uri.startsWith("content:")) return
        val parsed = Uri.parse(uri)
        for (modes in intArrayOf(GRANTS, Intent.FLAG_GRANT_READ_URI_PERMISSION)) {
            try {
                resolver.releasePersistableUriPermission(parsed, modes)
                return
            } catch (e: SecurityException) {
                // Not kept with these modes (or a file inside a picked folder): try the next.
            }
        }
    }

    /**
     * False when the provider refuses (the file may only be read, or the provider cannot delete)
     * or the file is not one Libri reached through the picker or keeps itself.
     */
    override fun delete(uri: String): Boolean = try {
        when {
            uri.startsWith(APP) -> appFile(uri.substring(APP.length))?.let { it.delete() || !it.exists() } ?: false
            uri.startsWith("content:") -> DocumentsContract.deleteDocument(resolver, Uri.parse(uri)).also { gone -> if (gone) forget(uri) }
            else -> false
        }
    } catch (e: Exception) {
        false
    }

    /** `kind` is one plain folder name ("covers"); anything that could lead out of `root` throws IllegalArgumentException. */
    override fun appFolder(kind: String): File {
        require(kind.isNotEmpty() && '/' !in kind && '\\' !in kind && kind != "." && kind != "..") { "not a folder name: $kind" }
        return File(root, kind).also { it.mkdirs() }
    }

    /** The phone's save dialog; the copy is written on a background thread, and `done` runs on the main thread. */
    override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, name)
        }
        showPicker(intent, { done(false) }) { data ->
            val uri = data.data
            if (uri == null) {
                done(false)
            } else {
                threads.background {
                    val written = try {
                        resolver.openOutputStream(uri, "wt")?.use { out -> source.inputStream().use { it.copyTo(out) } } != null
                    } catch (e: Exception) {
                        false
                    }
                    threads.main { done(written) }
                }
            }
        }
    }

    /**
     * Writes under "<name> (saving)" first and takes its own name only once whole, so a write stopped midway never
     * replaces a good file (FolderBackup.kt reads both). Where the provider cannot rename, the file is written under its
     * own name directly. Blocks.
     */
    override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean {
        try {
            val tree = Uri.parse(folder.uri)
            if (tree.scheme != ContentResolver.SCHEME_CONTENT) return false
            val parentId = if (sub.isEmpty()) DocumentsContract.getTreeDocumentId(tree) else folderIn(tree, sub, make = true) ?: return false
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
            val saving = tagged(name, "saving")
            val named = childrenNamed(tree, parentId, setOf(name, saving))
            named[saving]?.let { DocumentsContract.deleteDocument(resolver, it) }
            val passing = DocumentsContract.createDocument(resolver, parent, mime, saving)
            if (passing == null || !copyInto(source, passing)) {
                // Only a tidying: the answer is false already.
                passing?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                return false
            }
            // The good file is set aside, not deleted, until the new one has its name, and put back if it cannot.
            val old = named[name]
            val aside = old?.let { try { DocumentsContract.renameDocument(resolver, it, tagged(name, "old")) } catch (e: Exception) { null } }
            val renamed = if (old == null || aside != null) try { DocumentsContract.renameDocument(resolver, passing, name) } catch (e: Exception) { null } else null
            if (renamed != null) {
                // In its place: an old one that cannot be deleted must not make the write a failed one.
                aside?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                return true
            }
            // Put back where the provider lets it; where not, the direct write below decides the answer.
            aside?.let { runCatching { DocumentsContract.renameDocument(resolver, it, name) } }
            // No renaming here: written again under its own name, the whole copy under the passing name kept meanwhile.
            // An old file that cannot be deleted only makes the provider name the new one apart.
            old?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            val direct = DocumentsContract.createDocument(resolver, parent, mime, name)
            if (direct == null || !copyInto(source, direct)) return false
            // A passing copy that stays is deleted by the next write, which looks for one first.
            runCatching { DocumentsContract.deleteDocument(resolver, passing) }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    /** "<name> (<tag>).<ext>": a good file set aside ("old"), or one written until it is whole ("saving"). */
    private fun tagged(name: String, tag: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) "${name.substring(0, dot)} ($tag)${name.substring(dot)}" else "$name ($tag)"
    }

    /** The document id of the folder named `name` directly in a picked folder, made when missing and `make`; null when none. */
    private fun folderIn(tree: Uri, name: String, make: Boolean): String? {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        resolver.query(children, COLUMNS, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) return c.getString(0)
            }
        }
        if (!make) return null
        val made = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), DocumentsContract.Document.MIME_TYPE_DIR, name)
        return made?.let { DocumentsContract.getDocumentId(it) }
    }

    override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> {
        val keep = extensions.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val out = ArrayList<FileRef>()
        fun kept(name: String) = keep.isEmpty() || extensionOf(name) in keep
        val path = { name: String -> if (sub.isEmpty()) name else "$sub/$name" }
        try {
            val tree = Uri.parse(folder.uri)
            if (tree.scheme != ContentResolver.SCHEME_CONTENT) return out
            val parentId = if (sub.isEmpty()) DocumentsContract.getTreeDocumentId(tree) else folderIn(tree, sub, make = false) ?: return out
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId), COLUMNS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR || !kept(name)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    out.add(FileRef(id = Hash.of(uri), uri = uri, name = name, size = if (c.isNull(3)) -1L else c.getLong(3), mime = mime,
                        modified = if (c.isNull(4)) 0L else c.getLong(4), path = path(name)))
                }
            }
        } catch (e: Exception) {
            // Gone, or no longer allowed: nothing listed.
        }
        return out
    }

    /** Copies an app file into a document, whole; false when it could not be written. */
    private fun copyInto(source: File, document: Uri): Boolean = try {
        resolver.openOutputStream(document, "wt")?.use { out -> source.inputStream().use { it.copyTo(out) } } != null
    } catch (e: Exception) {
        false
    }

    /** The documents directly in the folder `parentId` of a picked tree whose names are among `names`, by name. */
    private fun childrenNamed(tree: Uri, parentId: String, names: Set<String>): Map<String, Uri> {
        val out = HashMap<String, Uri>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        resolver.query(children, COLUMNS, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if (name in names) out[name] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            }
        }
        return out
    }

    /**
     * Opens the share sheet on app files, copied into the share folder (the only one ShareProvider serves) on the import
     * thread; the app the reader picks is granted those files alone, read only.
     */
    override fun share(files: List<File>, mime: String) {
        if (files.isEmpty()) return
        threads.importing({
            val folder = ShareProvider.folder(context)
            folder.mkdirs()
            // Copies shared before (a book can be large) go once they are over an hour old.
            ShareProvider.tidy(context, "")
            files.map { f ->
                val target = File(folder, f.name)
                if (f.canonicalPath != target.canonicalPath) f.copyTo(target, overwrite = true)
                ShareProvider.uriFor(context, f.name)
            }
        }) { uris ->
            val a = activity() ?: return@importing
            val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // The grant reaches the app picked in the sheet, and the sheet's own preview, through the clip.
            send.clipData = ClipData.newRawUri("", uris[0]).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
            try {
                a.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: ActivityNotFoundException) {
                a.toast(Strings.Marks.NO_SHARE)
            }
        }
    }

    /**
     * The file a VIEW intent points at ("Open with Libri"), with a lasting permission when the sender grants one.
     * Asks the provider, so it blocks: call it off the main thread. Null when the file cannot be described.
     */
    fun fromIntent(uri: String): FileRef? {
        if (!uri.startsWith("content:")) return null
        val parsed = Uri.parse(uri)
        keep(parsed)
        return describe(parsed)
    }

    /**
     * Shows a picker through the activity; `canceled` when there is no answer, and also (posted,
     * so it still comes later) when there is no activity or no picker app.
     */
    private fun showPicker(intent: Intent, canceled: () -> Unit, picked: (Intent) -> Unit) {
        val shown = activity() ?: return threads.main { canceled() }
        try {
            shown.startPicker(intent) { data -> if (data == null) canceled() else picked(data) }
        } catch (e: ActivityNotFoundException) {
            threads.main { canceled() }
        }
    }

    /** Keeps reading and writing (writing lets the reader delete a book from the app), or reading alone where that is all the provider gives. */
    private fun keep(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, GRANTS)
        } catch (e: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e2: SecurityException) {
                // No lasting grant offered: the file stays readable while the app runs.
            }
        }
    }

    private fun describe(uri: Uri): FileRef? = try {
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val text = uri.toString()
            FileRef(
                id = Hash.of(text),
                uri = text,
                name = c.text(OpenableColumns.DISPLAY_NAME) ?: lastName(uri),
                size = c.number(OpenableColumns.SIZE) ?: -1L,
                mime = resolver.getType(uri) ?: "",
                modified = c.number(DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: 0L,
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun folderName(tree: Uri): String {
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = try {
            resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        return name ?: lastName(tree)
    }

    /** When a provider gives no name: the end of its document id ("primary:Books" → "Books"). */
    private fun lastName(uri: Uri): String = (uri.lastPathSegment ?: "").substringAfterLast('/').substringAfterLast(':')

    private fun scanTree(tree: Uri, documentId: String, path: String, extensions: Set<String>, out: MutableList<FileRef>, depth: Int) {
        if (depth > 16) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val cursor = resolver.query(children, COLUMNS, null, null, null) ?: throw IOException("the folder is not available: $children")
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (name.startsWith(".")) continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (name.endsWith(".sdr")) continue
                    scanTree(tree, id, "$path$name/", extensions, out, depth + 1)
                } else if (extensions.isEmpty() || extensionOf(name) in extensions) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    out.add(
                        FileRef(
                            id = Hash.of(uri),
                            uri = uri,
                            name = name,
                            size = if (c.isNull(3)) -1L else c.getLong(3),
                            mime = mime,
                            modified = if (c.isNull(4)) 0L else c.getLong(4),
                            path = "$path$name",
                        ),
                    )
                }
            }
        }
    }

    private fun readable(raw: String): Boolean = try {
        when {
            raw.startsWith(APP) -> appFile(raw.substring(APP.length))?.let { it.isFile && it.canRead() } ?: false
            raw.startsWith("file:") -> Uri.parse(raw).path?.let { File(it) }?.let { it.isFile && it.canRead() } ?: false
            raw.startsWith("content:") -> {
                val uri = Uri.parse(raw)
                if (isFolder(uri)) {
                    resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
                } else {
                    resolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                }
            }
            else -> false
        }
    } catch (e: Exception) {
        false
    }

    /** A picked folder's own URI (`…/tree/<id>`), not a file inside one (`…/tree/<id>/document/<id>`). */
    private fun isFolder(uri: Uri): Boolean = DocumentsContract.isTreeUri(uri) && uri.pathSegments.size == 2

    /** The seekable channel the interface promises: the descriptor itself when it is a file, else a copy (see [open]). */
    private fun seekable(descriptor: ParcelFileDescriptor): FileChannel {
        if (descriptor.statSize >= 0) return ParcelFileDescriptor.AutoCloseInputStream(descriptor).channel
        val copy = File.createTempFile("open-", ".part", context.cacheDir)
        try {
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input -> copy.outputStream().use { input.copyTo(it) } }
            // The name goes at once; the bytes stay readable through the open channel until it is closed.
            return FileInputStream(copy).channel
        } finally {
            copy.delete()
        }
    }

    /** One of the app's own files, by its path under `root`; null for a path that could lead out of it. */
    private fun appFile(path: String): File? {
        val parts = path.split('/')
        if (path.isEmpty() || path.startsWith("/") || parts.first() == "." || parts.any { it == ".." }) return null
        return File(root, parts.filter { it.isNotEmpty() && it != "." }.joinToString("/"))
    }

    private fun extensionOf(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        if (lower.endsWith(".fb2.zip")) return "fb2.zip"
        if (lower.endsWith(".dict.dz")) return "dict.dz"
        val dot = lower.lastIndexOf('.')
        return if (dot >= 0) lower.substring(dot + 1) else ""
    }

    private fun Cursor.text(column: String): String? {
        val i = getColumnIndex(column)
        return if (i >= 0 && !isNull(i)) getString(i) else null
    }

    private fun Cursor.number(column: String): Long? {
        val i = getColumnIndex(column)
        return if (i >= 0 && !isNull(i)) getLong(i) else null
    }

    companion object {
        private const val GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** The address of the app's own files, under files/ (`app://covers/…`). */
        const val APP = "app://"
        private const val PICTURES = "$APP${PictureBooks.FOLDER}/"

        private val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }
}
