package libri.app.screens.library

import android.content.Context
import android.view.View
import libri.app.kit.Icon
import libri.app.kit.SheetPanel
import libri.app.kit.Strings
import libri.app.shell.Sheet

/** Plus: add books one by one or a folder of them, or look through the folders again for new books and audiobooks. */
class AddSheet(private val screen: LibraryScreen) : Sheet() {
    override fun create(context: Context): View = SheetPanel(context, null, host.bottomInset()).apply {
        action(Strings.Library.ADD_BOOKS, Icon.FileAdd) {
            host.sheets.close()
            screen.shelf.addFiles()
        }
        action(Strings.Library.ADD_FOLDER, Icon.FolderAdd) {
            host.sheets.close()
            screen.shelf.addFolder()
        }
        action(Strings.Listen.RESCAN, Icon.Refresh) {
            host.sheets.close()
            screen.rescanAll()
        }
        // The files left out of a list, back unticked: the only way back to them.
        if (screen.leftOutCount > 0) action(Strings.Library.leftOut(screen.leftOutCount), Icon.Folder) {
            host.sheets.close()
            screen.showLeftOut()
        }
    }
}
