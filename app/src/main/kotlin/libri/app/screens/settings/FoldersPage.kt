package libri.app.screens.settings

import android.content.Context
import android.view.Gravity
import libri.app.kit.WideKey
import libri.app.kit.Confirm
import libri.app.kit.Icon
import libri.app.kit.JoinedRows
import libri.app.kit.Key
import libri.app.kit.Label
import libri.app.kit.Row
import libri.app.kit.ShowRow
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.screens.library.LibraryScreen
import libri.app.shell.CrashLog
import libri.core.library.agoWords
import libri.core.library.folderPath
import libri.core.model.BookRecord
import libri.core.model.FolderRecord
import libri.core.platform.FolderRef

/**
 * Folders, as one list: the book folders joined in one box, each with its close cell; Add a folder and Add files; when
 * it last looked, and Rescan. The fonts folder has its own page.
 */
class FoldersPage : SettingsPage(Strings.Settings.FOLDERS) {
    /** What the page shows, read on the database thread; null until read. */
    private class Known(
        val folders: List<FolderRecord>,
        val books: List<BookRecord>,
        val fontsUri: String?,
    )

    private var known: Known? = null

    override fun start() = read()

    private fun read() {
        app.threads.load({
            app.fonts.read()
            // Not read: the page shows with no folders listed, and the failure is noted.
            runCatching { Known(app.library.folders(), app.library.books(), app.fonts.folder()?.uri) }
                .onFailure { e -> CrashLog.step("settings: the library's folders not read (${e.javaClass.simpleName})") }
                .getOrNull()
        }) { k ->
            known = k
            render()
        }
    }

    private val shelfScreen: LibraryScreen? get() = host.screens.all().firstOrNull() as? LibraryScreen

    override fun fill(context: Context) {
        val w = Strings.Settings
        val k = known
        if (k != null) {
            heading(w.YOUR_FOLDERS)
            val box = JoinedRows(context)
            // A folder can give books and fonts at once: removing the books keeps access for the fonts.
            for (f in k.folders) {
                val contents = Strings.Library.books(k.books.count { it.folderId == f.id })
                val keep = f.folder.uri == k.fontsUri
                folderRow(box, f.folder.name, countAndPlace(contents, f.folder)) {
                    confirmRemove(f.folder.name, contents) { app.library.removeFolder(f.id, keep) }
                }
            }
            val singles = k.books.count { it.folderId == null }
            if (singles > 0) folderRow(box, w.ONE_BY_ONE, Strings.Library.books(singles), null)
            if (box.childCount == 0) add(Label(context, Tokens.BODY, muted = true).apply { text = w.NO_FOLDERS }) else add(box)
        }
        val adds = JoinedRows(context)
        adds.cells(
            WideKey(context, w.ADD_FOLDER, icon = Icon.FolderAdd, chevron = false).apply { onTap { adding(true) } } to 1f,
            WideKey(context, w.ADD_FILES, icon = Icon.FileAdd, chevron = false).apply { onTap { adding(false) } } to 1f,
        )
        add(adds, Tokens.S4)

        if (k != null && k.folders.isNotEmpty()) {
            heading(w.LOOKING_FOR_FILES)
            val at = app.lastLooked
            // When it last looked only shows; Rescan, the mark before the word as on the Add sheet, is the key.
            val last = Label(context, Tokens.SMALL, muted = true).apply {
                text = if (at == 0L) w.NOT_LOOKED else w.lastLooked(agoWords(at, System.currentTimeMillis()))
                gravity = Gravity.CENTER_VERTICAL
                // In line with the rows' words above it.
                setPadding(Tokens.dp(context, Row.PAD), 0, Tokens.dp(context, Tokens.S3), 0)
            }
            val rescan = WideKey(context, w.RESCAN, icon = Icon.Refresh, chevron = false).apply { onTap { shelfScreen?.rescanAll { read() } } }
            val looking = JoinedRows(context)
            looking.cells(last to 1f, rescan to 0f)
            add(looking)
        }
    }

    /** A folder (or the files picked one by one) in the box: its mark, name, what it holds and where; its close cell. */
    private fun folderRow(box: JoinedRows, name: String, under: String, remove: (() -> Unit)?) {
        val row = ShowRow(box.context, name, under, icon = Icon.Folder)
        if (remove == null) { box.row(row); return }
        val x = Key(box.context, Icon.Close, Strings.Settings.removeNamed(name)).also { it.quiet = true }
        x.onTap(remove)
        box.cells(row to 1f, x to 0f)
    }

    /** Where a folder is, its own name left out of its path: "54 books · Internal storage". */
    private fun countAndPlace(count: String, folder: FolderRef): String {
        val path = folderPath(folder.uri).split(" › ").toMutableList()
        if (path.size > 1 && path.last() == folder.name) path.removeAt(path.size - 1)
        return "$count · ${path.joinToString(" › ")}"
    }

    /** Removes a folder once confirmed; `contents` is what leaves with it ("54 books"). */
    private fun confirmRemove(name: String, contents: String, remove: () -> Unit) {
        val w = Strings.Settings
        Confirm(host, "${w.REMOVE_FOLDER}\n\n${w.removeFolder(name, contents)}", w.REMOVE, w.CANCEL).show { yes ->
            if (!yes) return@show
            app.threads.load({ runCatching { remove() } }) { result ->
                toast(if (result.isSuccess) w.FOLDER_REMOVED else Strings.Errors.MISSING)
                read()
            }
        }
    }

    /** Adds a folder or files through the shelf, then reads the page again. */
    private fun adding(folder: Boolean) {
        val screen = shelfScreen ?: return
        if (folder) screen.shelf.addFolder { read() } else screen.shelf.addFiles { read() }
    }
}
