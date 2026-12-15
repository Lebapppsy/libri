package libri.app

import libri.app.shared.Backups
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.platform.MemoryStorage
import libri.core.platform.Storage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.channels.FileChannel
import java.util.Calendar
import java.util.Date

/**
 * The library as one file (shared/Backups): an export named by its day, the only one kept in the app and never left cut
 * short; and when a book folder's own backup is offered back, which a reinstall's first book must not hide.
 */
class BackupsTest {
    @get:Rule val temp = TemporaryFolder()

    /** A picked folder's JSON files, by subfolder, as the phone would list and open them; nothing else is asked of it. */
    private class FolderFiles(private val dir: File) : Files {
        private val listed = HashMap<String, MutableList<FileRef>>()

        fun put(sub: String, name: String, text: String) {
            val file = File(File(dir, sub.ifEmpty { "top" }), name).apply { parentFile.mkdirs(); writeText(text) }
            val uri = file.toURI().toString()
            listed.getOrPut(sub) { ArrayList() } += FileRef(uri, uri, name, file.length(), "application/json", 1_000)
        }

        override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> = listed[sub].orEmpty()
        override fun open(uri: String): FileChannel? =
            listed.values.flatten().firstOrNull { it.uri == uri }?.let { FileChannel.open(File(URI(uri)).toPath()) }
        override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) { error("not asked") }
        override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) { error("not asked") }
        override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> = error("not asked")
        override fun canRead(uris: List<String>): BooleanArray = error("not asked")
        override fun forget(uri: String) { error("not asked") }
        override fun delete(uri: String): Boolean = error("not asked")
        override fun appFolder(kind: String): File = error("not asked")
        override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) { error("not asked") }
        override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean = error("not asked")
        override fun share(files: List<File>, mime: String) { error("not asked") }
    }

    private val folder = FolderRef("f1", "content://books/tree/Books", "Books")

    /** A library file as an export writes its head: what it is and when it was made. */
    private fun library(exportedAt: Long) = """{"kind":"libri-library","exportedAt":$exportedAt,"stores":{}}"""

    /** A folder holding a backup saved at `savedAt`, in its hidden folder. */
    private fun folderWithBackup(savedAt: Long) = FolderFiles(temp.newFolder()).apply {
        put(".libri", "Libri backup 2026-12-14 1200.json", library(savedAt))
    }

    /** This install has put a backup of its own into a folder. */
    private fun MemoryStorage.wroteOwnBackup() = apply { put(Storage.SETTINGS, "folderBackupAt", 1_765_700_000_000L) }

    private fun noon(year: Int, month: Int, day: Int): Date = Calendar.getInstance().apply { clear(); set(year, month, day, 12, 0) }.time

    @Test fun aFreshInstallWithAnEmptyShelfIsOfferedTheFoldersBackup() {
        val offered = Backups.folderBackupToOffer(MemoryStorage(), folderWithBackup(1_765_713_600_000L), folder, hasShelf = false)
        assertNotNull(offered)
        assertEquals(1_765_713_600_000L, offered!!.first.savedAt)
        assertFalse(offered.second)
    }

    @Test fun aBookAddedFirstAfterAReinstallDoesNotHideTheOffer() {
        val offered = Backups.folderBackupToOffer(MemoryStorage(), folderWithBackup(1_765_713_600_000L), folder, hasShelf = true)
        assertNotNull(offered)
        // The offer then says the books on the shelf stay.
        assertTrue(offered!!.second)
    }

    @Test fun aShelfIsNotOfferedABackupOnceThisInstallHasWrittenItsOwn() {
        val files = folderWithBackup(1_765_713_600_000L)
        assertNull(Backups.folderBackupToOffer(MemoryStorage().wroteOwnBackup(), files, folder, hasShelf = true))
    }

    @Test fun anEmptyShelfIsOfferedTheBackupEvenAfterThisInstallWroteItsOwn() {
        val files = folderWithBackup(1_765_713_600_000L)
        assertNotNull(Backups.folderBackupToOffer(MemoryStorage().wroteOwnBackup(), files, folder, hasShelf = false))
    }

    @Test fun aFolderWithNoLibraryFileOffersNothing() {
        val empty = FolderFiles(temp.newFolder())
        assertNull(Backups.folderBackupToOffer(MemoryStorage(), empty, folder, hasShelf = false))
        val other = FolderFiles(temp.newFolder())
        other.put(".libri", "Libri backup 2026-12-14 1200.json", """{"kind":"something-else"}""")
        assertNull(Backups.folderBackupToOffer(MemoryStorage(), other, folder, hasShelf = false))
    }

    @Test fun anExportIsNamedByItsDayAndTheExportsBeforeItAreDeleted() {
        val exports = temp.newFolder("exports")
        File(exports, "Libri library 2026-12-01.json").writeText("older")
        File(exports, "Libri library 2026-12-07.json").writeText("old")
        val file = Backups.writeExport(exports, noon(2026, Calendar.DECEMBER, 14)) { it.write("the library".toByteArray()) }
        assertEquals("Libri library 2026-12-14.json", file.name)
        assertEquals(listOf(file.name), exports.list()!!.toList())
        assertArrayEquals("the library".toByteArray(), file.readBytes())
    }

    @Test fun anExportCutShortByAFailureLeavesNoFileAndSaysSo() {
        val exports = temp.newFolder("exports")
        val failed = assertThrows(IOException::class.java) {
            Backups.writeExport(exports, noon(2026, Calendar.DECEMBER, 14)) {
                it.write("half of the libr".toByteArray())
                throw IOException("the phone is full")
            }
        }
        assertEquals("the phone is full", failed.message)
        assertFalse(File(exports, "Libri library 2026-12-14.json").exists())
    }
}
