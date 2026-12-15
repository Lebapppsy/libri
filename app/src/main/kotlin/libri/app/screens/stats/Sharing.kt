package libri.app.screens.stats

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import libri.app.kit.Strings
import libri.app.shell.MainActivity

/**
 * A picture handed to Android's share sheet only when the reader taps Share (rule 4). The app picked there is granted
 * that one file, read only, through ShareProvider.
 */
object Sharing {
    /** Opens the share sheet on a picture already written by [SharePrep]; `type` its MIME type. Main thread. */
    fun send(host: MainActivity, uri: Uri, type: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(type)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The grant must reach the app picked in the sheet, and the sheet's own preview.
        send.clipData = ClipData.newRawUri("", uri)
        try {
            host.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            host.toast(Strings.Stats.NO_SHARE)
        }
    }
}
