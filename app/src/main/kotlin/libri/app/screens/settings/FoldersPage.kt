package libri.app.screens.settings

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import libri.app.kit.WideKey
import libri.app.kit.Confirm
import libri.app.kit.FlowRow
import libri.app.kit.Icon
import libri.app.kit.Key
import libri.app.kit.IconMark
import libri.app.kit.Label
import libri.app.kit.SmallBox
import libri.app.kit.Strings
import libri.app.kit.TickChip
import libri.app.kit.Tokens
import libri.app.kit.equalRow
import libri.app.screens.library.LibraryScreen
import libri.app.shell.CrashLog
import libri.core.library.agoWords
import libri.core.library.folderPath
import libri.core.model.AudiobookRecord
import libri.core.model.BookRecord
import libri.core.model.FolderRecord
import libri.core.platform.FolderRef

/**
 * Folders: every book and audiobook folder in a row of its own, Add a folder and Add files, Rescan beside when it last
 * looked, and which shelves the library shows. The fonts folder has its own page.
 */
class FoldersPage : SettingsPage(Strings.Settings.FOLDERS) {
    /** What the page shows, read on the database thread; null until read. */
    private class Known(
        val folders: List<FolderRecord>,
        val books: List<BookRecord>,
        val audiobooks: List<AudiobookRecord>,
        /** Audio folders added with nothing in them yet. */
        val keptAudio: List<FolderRef>,
        val fontsUri: String?,
    )

    private var known: Known? = null

    override fun start() = read()

    private fun read() {
        app.threads.load({
            app.fonts.read()
            // Not read: the page shows with no folders listed, and the failure is noted.
            runCatching { Known(app.library.folders(), app.library.books(), app.audiobooks.list(), app.audiobooks.keptFolders(), app.fonts.folder()?.uri) }
                .onFailure { e -> CrashLog.step("settings: the library's folders not read (${e.javaClass.simpleName})") }
                .getOrNull()
        }) { k ->
            known = k
            render()
        }
    }

    private val shelfScreen: LibraryScreen? get() = host.screens.all().firstOrNull() as? LibraryScreen

    override fun fill(context: Context) {
        val s = app.settings
        val w = Strings.Settings
        val k = known
        if (k != null) {
            val rows = ArrayList<View>()
            // A folder can give books, audiobooks and fonts at once: removing one kind keeps access for the others.
            val audioUris = k.audiobooks.mapNotNull { it.source.folder?.uri }.toSet() + k.keptAudio.map { it.uri }
            val bookUris = k.folders.map { it.folder.uri }.toSet()
            if (s.books) {
                for (f in k.folders) {
                    val contents = Strings.Library.books(k.books.count { it.folderId == f.id })
                    val keep = f.folder.uri in audioUris || f.folder.uri == k.fontsUri
                    rows += folderRow(context, f.folder.name, countAndPlace(contents, f.folder)) {
                        confirmRemove(f.folder.name, contents) { app.library.removeFolder(f.id, keep) }
                    }
                }
                val singles = k.books.count { it.folderId == null }
                if (singles > 0) rows += folderRow(context, w.ONE_BY_ONE, Strings.Library.books(singles), null)
            }
            if (s.audiobooks) {
                for ((folder, count) in audioFolders(k.audiobooks, k.keptAudio)) {
                    val contents = Strings.Listen.audiobooks(count)
                    val keep = folder.uri in bookUris || folder.uri == k.fontsUri
                    rows += folderRow(context, folder.name, countAndPlace(contents, folder)) {
                        confirmRemove(folder.name, contents) { app.audiobooks.removeFolder(folder.uri, keep) }
                    }
                }
                val singles = k.audiobooks.count { it.source.folder == null }
                if (singles > 0) rows += folderRow(context, w.ONE_BY_ONE, Strings.Listen.audiobooks(singles), null)
            }
            if (rows.isEmpty()) add(Label(context, Tokens.BODY, muted = true).apply { text = w.NO_FOLDERS })
            rows.forEachIndexed { i, r -> add(r, if (i > 0) Tokens.S3 else 0f) }
        }
        val addFolder = WideKey(context, w.ADD_FOLDER, icon = Icon.FolderAdd, chevron = false).apply { onTap { adding(true) } }
        val addFiles = WideKey(context, w.ADD_FILES, icon = Icon.FileAdd, chevron = false).apply { onTap { adding(false) } }
        add(equalRow(context, listOf(addFolder, addFiles)), Tokens.S4)
        if (k != null && (k.folders.isNotEmpty() || k.keptAudio.isNotEmpty() || k.audiobooks.any { it.source.folder != null })) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val at = app.lastLooked
            line.addView(Label(context, Tokens.SMALL, muted = true).apply {
                text = if (at == 0L) w.NOT_LOOKED else w.lastLooked(agoWords(at, System.currentTimeMillis()))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(SmallBox(context, w.RESCAN, Icon.Refresh).apply { onTap { shelfScreen?.rescanAll { read() } } })
            add(line, Tokens.S4)
        }

        heading(w.SHOW_ON_SHELF)
        val chips = FlowRow(context)
        // Books or audiobooks on or off; at least one stays on (turning off the last turns the other on).
        fun show(byBooks: Boolean, on: Boolean) {
            var books = if (byBooks) on else app.settings.books
            var audiobooks = if (byBooks) app.settings.audiobooks else on
            if (!books && !audiobooks) if (byBooks) audiobooks = true else books = true
            update(app.settings.copy(books = books, audiobooks = audiobooks))
        }
        chips.addView(TickChip(context, w.SHELF_BOOKS).apply { on = s.books; onTap { show(true, !s.books) } })
        chips.addView(TickChip(context, w.SHELF_AUDIOBOOKS).apply { on = s.audiobooks; onTap { show(false, !s.audiobooks) } })
        add(chips)
    }

    /** A folder (or the files picked one by one): a folder mark, its name, what it holds and where, a close mark. */
    private fun folderRow(context: Context, name: String, under: String, remove: (() -> Unit)?): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Tokens.dp(context, Tokens.ROW)
        }
        row.addView(IconMark(context, Icon.Folder))
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(Label(context, Tokens.BODY).apply { this.text = name }.oneLine())
        text.addView(Label(context, Tokens.SMALL, muted = true).apply { this.text = under }.oneLine())
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, Tokens.S4) })
        if (remove != null) {
            val x = Key(context, Icon.Close, Strings.Settings.removeNamed(name)).also { it.quiet = true }
            x.onTap(remove)
            row.addView(x, LinearLayout.LayoutParams(Tokens.dp(context, Tokens.TOUCH), Tokens.dp(context, Tokens.TOUCH)))
        }
        return row
    }

    /** Where a folder is, its own name left out of its path: "54 books · Internal storage". */
    private fun countAndPlace(count: String, folder: FolderRef): String {
        val path = folderPath(folder.uri).split(" › ").toMutableList()
        if (path.size > 1 && path.last() == folder.name) path.removeAt(path.size - 1)
        return "$count · ${path.joinToString(" › ")}"
    }

    /** The folders audiobooks came from, each with how many, in the order first met; then those with none in them yet. */
    private fun audioFolders(audiobooks: List<AudiobookRecord>, kept: List<FolderRef>): List<Pair<FolderRef, Int>> {
        val folders = LinkedHashMap<String, Pair<FolderRef, Int>>()
        for (a in audiobooks) {
            val f = a.source.folder ?: continue
            folders[f.uri] = Pair(folders[f.uri]?.first ?: f, (folders[f.uri]?.second ?: 0) + 1)
        }
        for (f in kept) folders.getOrPut(f.uri) { Pair(f, 0) }
        return folders.values.toList()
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

    /**
     * Adds a folder or files through the shelf, then reads the page again: to the audiobooks when they alone are shown,
     * since a book folder added then would show up nowhere.
     */
    private fun adding(folder: Boolean) {
        val screen = shelfScreen ?: return
        val s = app.settings
        if (!s.books && s.audiobooks) {
            if (folder) screen.audio.addFolder { read() } else screen.audio.addFiles { read() }
            return
        }
        if (folder) screen.shelf.addFolder { read() } else screen.shelf.addFiles { read() }
    }
}
