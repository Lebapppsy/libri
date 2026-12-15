package libri.core

import libri.core.library.folderPath
import org.junit.Assert.assertEquals
import org.junit.Test

/** The folder-path case of test/reader-core.test.ts ("folder paths"). */
class FolderPathTest {
    @Test fun saysWhereAPickedFolderIs() {
        assertEquals("Internal storage › Books › Fantasy", folderPath("content://com.android.externalstorage.documents/tree/primary%3ABooks%2FFantasy"))
        assertEquals("SD card › Audio", folderPath("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AAudio"))
        assertEquals("Internal storage", folderPath("content://x/tree/primary%3A"))
    }
}
