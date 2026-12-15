package libri.app.screens.settings

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import libri.app.kit.WideKey
import libri.app.kit.Confirm
import libri.app.kit.Icon
import libri.app.kit.IconMark
import libri.app.kit.Label
import libri.app.kit.Menu
import libri.app.kit.Strings
import libri.app.kit.Tokens
import libri.app.kit.equalRow
import libri.app.shared.Backups
import libri.core.library.FOLDER_BACKUPS_KEPT
import libri.core.library.FOLDER_BACKUP_EVERY_MS
import libri.core.library.folderBackupAt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup: Export and Import side by side, then what a backup holds, what it leaves and when it is made; the copy in the
 * book folder says when it was last written.
 */
class BackupPage : SettingsPage(Strings.Settings.BACKUP) {
    /** When the copy last went into a book folder: null before it is read, 0 when never or when no book folder is left. */
    private var lastInFolder: Long? = null
    private var busy = false

    /** Read each time the page shows: leaving the app (a picker too) may have written a copy into the folder. */
    override fun onShow() {
        app.threads.load({
            // With no book folder left, the last copy is not where the page would say it is.
            if (app.library.folders().isEmpty()) 0L else folderBackupAt(app.platform.storage) ?: 0L
        }) { at ->
            lastInFolder = at
            render()
        }
    }

    override fun fill(context: Context) {
        val w = Strings.Settings
        val export = WideKey(context, w.EXPORT, icon = Icon.Export, chevron = false).apply { contentDescription = w.EXPORT_LONG; onTap { exportAll(this) } }
        val import = WideKey(context, w.IMPORT, icon = Icon.Download, chevron = false).apply { contentDescription = w.IMPORT_LONG; onTap { importAll() } }
        add(equalRow(context, listOf(export, import)), Tokens.S5)

        heading(w.IN_BACKUP)
        for (name in w.HOLDS) add(line(context, Icon.Check, name))
        heading(w.NOT_IN)
        add(line(context, Icon.Close, w.LEAVES))
        heading(w.WHEN)
        add(line(context, Icon.Screen, w.ON_PHONE, w.AFTER_CHANGE))
        val hours = Math.round(FOLDER_BACKUP_EVERY_MS / 3_600_000.0).toInt()
        val said = when (val at = lastInFolder) {
            null -> null
            0L -> w.NOT_IN_FOLDER_YET
            else -> w.lastInFolder(SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(at)))
        }
        add(line(context, Icon.Folder, w.IN_FOLDER, w.every(hours, FOLDER_BACKUPS_KEPT), said))
    }

    private fun line(context: Context, mark: Icon, name: String, vararg said: String?): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, Tokens.dp(context, 6f), 0, Tokens.dp(context, 6f))
        }
        row.addView(IconMark(context, mark, 18f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Tokens.dp(context, 1f)
        })
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(Label(context, Tokens.BODY).apply { this.text = name })
        for (s in said) if (s != null) text.addView(Label(context, Tokens.SMALL, muted = true).apply { this.text = s; setPadding(0, Tokens.dp(context, 2f), 0, 0) })
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Tokens.dp(context, Tokens.S4) })
        return row
    }

    /** The whole library as one file, saved where the reader picks or shared. */
    private fun exportAll(anchor: View) {
        if (busy) return
        busy = true
        Backups.export(host) { file ->
            busy = false
            if (file == null) return@export toast(Strings.Settings.NOT_EXPORTED)
            val files = app.platform.files
            Menu(anchor.context)
                .item(Strings.Settings.SAVE_TO_PHONE, Icon.Export) {
                    files.saveAs(file, file.name, "application/json") { saved -> if (saved) toast(Strings.Settings.SAVED) }
                }
                .item(Strings.Settings.SHARE, Icon.Share) {
                    files.share(listOf(file), "application/json")
                }
                .show(anchor)
        }
    }

    /** A library file read in over this one; Libri starts again with it. */
    private fun importAll() {
        app.platform.files.pickFiles(false, listOf("application/json", "*/*")) { refs ->
            val ref = refs.firstOrNull() ?: return@pickFiles
            val w = Strings.Settings
            Confirm(host, "${w.IMPORT_QUESTION}\n\n${w.importText(ref.name)}", w.IMPORT_YES, w.CANCEL).show { yes ->
                if (!yes) return@show
                app.threads.load({ Backups.read(host, ref) }) { bytes ->
                    if (bytes == null) toast(Strings.Errors.MISSING) else Backups.importAndRestart(host, bytes)
                }
            }
        }
    }
}
