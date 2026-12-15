package libri.app.shell

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import libri.app.kit.Strings
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * How Libri last closed when the crash log cannot see it (killed for memory, frozen, a native crash), from Android's
 * getHistoricalProcessExitReasons, as one line in Report a problem's report.
 */
object LastExit {
    /** Null when Libri last closed in another way, or nothing is known. */
    @Volatile var line: String? = null
        private set

    /** When Libri last ended on its own as Android saw it (frozen, or a native or Java crash), or 0. */
    @Volatile var unexpectedAt = 0L
        private set

    /** Blocks: at start, off the main thread. */
    fun read(context: Context) {
        val info = try {
            context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 1)?.firstOrNull()
        } catch (e: RuntimeException) {
            null
        } ?: return
        if (info.reason == ApplicationExitInfo.REASON_ANR || info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            info.reason == ApplicationExitInfo.REASON_CRASH) unexpectedAt = info.timestamp
        val why = when (info.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> Strings.Settings.EXIT_MEMORY
            ApplicationExitInfo.REASON_ANR -> Strings.Settings.EXIT_FROZEN
            ApplicationExitInfo.REASON_CRASH_NATIVE -> Strings.Settings.EXIT_NATIVE
            else -> return
        }
        val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.US).format(Date(info.timestamp))
        line = Strings.Settings.lastExit(why, time)
    }
}
