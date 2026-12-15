package libri.app.screens.library

import android.content.Context
import android.view.View
import libri.app.kit.Icon
import libri.app.kit.Label
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.shell.Sheet
import libri.core.library.Grants
import libri.core.platform.FolderRef

// Notes on reaching the reader's files, shown before the system pickers.

private fun SheetPanel.line(context: Context, words: String) {
    body.addView(Label(context, Tokens.BODY).apply {
        text = words
        setPadding(0, 0, 0, Tokens.dp(context, Tokens.S4))
    })
}

/** Before the folder picker, every time: Android does not let apps take the Download folder itself, nor the storage's root. */
class FolderNoteSheet(private val pickFolder: () -> Unit, private val addFiles: () -> Unit) : Sheet() {
    override fun create(context: Context): View = SheetPanel(context, null, host.bottomInset()).apply {
        line(context, Strings.Library.FOLDER_NOTE)
        action(Strings.Library.PICK_A_FOLDER, Icon.FolderAdd) { host.sheets.close(); pickFolder() }
        action(Strings.Library.ADD_THE_FILES, Icon.FileAdd) { host.sheets.close(); addFiles() }
    }
}

/** Before the file picker, when the app holds nearly as many lasting permissions as Android keeps (Grants). */
class GrantsNoteSheet(private val kept: Int, private val addFolder: () -> Unit, private val addFiles: () -> Unit) : Sheet() {
    override fun create(context: Context): View = SheetPanel(context, null, host.bottomInset()).apply {
        line(context, Strings.Library.grantsNote(Grants.MOST, kept))
        action(Strings.Library.ADD_A_FOLDER, Icon.FolderAdd) { host.sheets.close(); addFolder() }
        action(Strings.Library.ADD_FILES_ANYWAY, Icon.FileAdd) { host.sheets.close(); addFiles() }
    }
}

/** A folder a look could not read, with a key that opens the picker at it to give access again. */
class FolderAccessSheet(private val folder: FolderRef, private val giveAccess: () -> Unit) : Sheet() {
    override fun create(context: Context): View = SheetPanel(context, null, host.bottomInset()).apply {
        line(context, Strings.Library.folderGone(folder.name))
        action(Strings.Library.GIVE_ACCESS, Icon.Folder) { host.sheets.close(); giveAccess() }
    }
}
