package libri.core

import libri.core.audio.Audiobooks
import libri.core.audio.Chapter
import libri.core.audio.FolderGroup
import libri.core.audio.authorFromDir
import libri.core.audio.bookDirOf
import libri.core.audio.needsAlbums
import libri.core.audio.planAudioFolder
import libri.core.model.AudiobookRecord
import libri.core.model.AudioTrack
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.platform.MemoryStorage
import libri.core.platform.Storage
import libri.core.util.Hash
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.channels.FileChannel

/** test/audiobooks.test.ts: chapters and progress, the Audiobooks store, folder plans and the chapter line. */
class AudiobooksTest {
    private fun track(title: String, durationMs: Long = -1) = AudioTrack("c://$title", "$title.mp3", title, durationMs)

    /** Files whose folders list URIs; every file is ten bytes of nothing and can be read. */
    private class FakeFiles(val entries: MutableMap<String, List<String>>, val refOf: (String) -> FileRef = ::plainRef) : Files {
        val root: File = java.nio.file.Files.createTempDirectory("audiobooks").toFile()
        override fun pickFiles(multiple: Boolean, mimeTypes: List<String>, done: (List<FileRef>) -> Unit) = done(emptyList())
        override fun pickFolder(startAt: String?, done: (FolderRef?) -> Unit) = done(null)
        override fun scan(folder: FolderRef, extensions: List<String>): List<FileRef> = (entries[folder.uri] ?: emptyList()).map(refOf)
        override fun open(uri: String): FileChannel = BytesChannel(ByteArray(10), ArrayList())
        override fun canRead(uris: List<String>): BooleanArray = BooleanArray(uris.size) { true }
        override fun forget(uri: String) {}
        override fun delete(uri: String): Boolean = true
        override fun appFolder(kind: String): File = File(root, kind).also { it.mkdirs() }
        override fun saveAs(source: File, name: String, mime: String, done: (Boolean) -> Unit) = done(false)
        override fun writeIntoFolder(folder: FolderRef, source: File, name: String, mime: String, sub: String): Boolean = false
        override fun listIn(folder: FolderRef, sub: String, extensions: List<String>): List<FileRef> = emptyList()
        override fun share(files: List<File>, mime: String) {}

        companion object {
            fun plainRef(uri: String): FileRef {
                val name = uri.substringAfterLast('/')
                return FileRef(Hash.of(uri), uri, name, 10, "", 0, name)
            }
        }
    }

    // describe('an audiobook title naming its series again')

    // describe('audiobook chapters and progress')

    // describe('Audiobooks')

    @Test fun addsAFolderOfMp3sInNaturalOrderWithTitlesFromFileNames() {
        val folder = FolderRef("f", "tree://book", "My Audiobook")
        val books = Audiobooks(FakeFiles(mutableMapOf("tree://book" to listOf("c://10 - Ten.mp3", "c://2 - Two.mp3", "c://1 - One.mp3"))), MemoryStorage())
        val record = books.addFolder(folder).first()
        assertEquals("My Audiobook", record.title)
        assertEquals(listOf("One", "Two", "Ten"), record.tracks.map { it.title })
        assertEquals(1, books.list().size)
    }

    @Test fun keepsAFolderWithNoAudioYetAndKeepsBookmarksPerAudiobook() {
        // An empty folder can be added to Listen too. Kept with nothing in it, looked in with the others, its
        // audiobooks come in when they are put there; let go of, it is looked in no more.
        val storage = MemoryStorage()
        val entries = mutableMapOf("tree://empty" to emptyList<String>())
        val books = Audiobooks(FakeFiles(entries), storage)
        assertEquals(emptyList<AudiobookRecord>(), books.addFolder(FolderRef("e", "tree://empty", "Empty")))
        assertEquals(listOf("Empty"), books.keptFolders().map { it.name })
        assertEquals(0, books.refreshFolders().fresh.size)
        entries["tree://empty"] = listOf("c://Dune.m4b")
        assertEquals(1, books.addPlanned(books.refreshFolders().fresh).size)
        assertEquals(listOf("Dune"), books.list().map { it.title })
        books.removeFolder("tree://empty")
        assertEquals(emptyList<FolderRef>(), books.keptFolders())
        assertEquals(emptyList<AudiobookRecord>(), books.list())
        // Kept in the library's store, so it is still there when the app starts again.
        assertEquals(emptyList<FolderRef>(), Audiobooks(FakeFiles(entries), storage).keptFolders())
        Audiobooks(FakeFiles(entries), storage).addFolder(FolderRef("o", "tree://other", "Other"))
        assertEquals(listOf("Other"), Audiobooks(FakeFiles(entries), storage).keptFolders().map { it.name })
        books.addBookmark("book1", 0, 5000, "One")
        books.addBookmark("book1", 0, 1000, "One")
        books.addBookmark("book2", 1, 0, "Two")
        assertEquals(listOf(1000L, 5000L), books.bookmarks("book1").map { it.positionMs })
    }

    @Test fun dropsAudiobooksWhoseFilesAreGoneAndPicksUpNewOnes() {
        val entries = mutableMapOf("tree://shelf" to listOf("c://Dune/1.mp3", "c://Dune/2.mp3", "c://Myths of Old.m4b"))
        val books = Audiobooks(FakeFiles(entries), MemoryStorage())
        books.addFolder(FolderRef("s", "tree://shelf", "Shelf"))
        fun files() = books.list().map { b -> b.tracks.joinToString(" ") { it.uri } }.sorted()
        assertEquals(listOf("c://Dune/1.mp3 c://Dune/2.mp3", "c://Myths of Old.m4b"), files())
        entries["tree://shelf"] = listOf("c://Dune/1.mp3", "c://Dune/2.mp3", "c://Hobbit.m4b")
        books.refreshFolders().let { assertEquals(1, it.removed); assertEquals(1, books.addPlanned(it.fresh).size) }
        assertEquals(listOf("c://Dune/1.mp3 c://Dune/2.mp3", "c://Hobbit.m4b"), files())
        // With the other book gone the rest is the whole folder: it stays the one audiobook it was.
        entries["tree://shelf"] = listOf("c://Dune/1.mp3", "c://Dune/2.mp3")
        books.refreshFolders().let { assertEquals(0, it.fresh.size); assertEquals(1, it.removed) }
        assertEquals(listOf("c://Dune/1.mp3 c://Dune/2.mp3"), files())
    }

    @Test fun leavesAudiobooksAloneWhenTheirFolderComesBackEmptyAndKeepsAMissingOneForItsReturn() {
        val entries = mutableMapOf("tree://shelf" to listOf("c://Dune/1.mp3", "c://Dune/2.mp3", "c://Myths of Old.m4b"))
        val books = Audiobooks(FakeFiles(entries), MemoryStorage())
        books.addFolder(FolderRef("s", "tree://shelf", "Shelf"))
        entries["tree://shelf"] = emptyList()
        books.refreshFolders().let { assertEquals(0, it.fresh.size); assertEquals(0, it.removed) }
        assertEquals(2, books.list().size)
        entries["tree://shelf"] = listOf("c://Dune/1.mp3", "c://Dune/2.mp3")
        books.refreshFolders()
        assertEquals(1, books.list().size)
        entries["tree://shelf"] = listOf("c://Dune/1.mp3", "c://Dune/2.mp3", "c://Myths of Old.m4b")
        books.refreshFolders()
        assertEquals(2, books.list().size)
    }

    @Test fun keepsOneOfAnAudiobookAddedTwiceTheOneOpenedLast() {
        val storage = MemoryStorage()
        val books = Audiobooks(FakeFiles(mutableMapOf("tree://b" to listOf("c://1.mp3", "c://2.mp3"))), storage)
        val first = books.addFolder(FolderRef("b", "tree://b", "B")).first()
        @Suppress("UNCHECKED_CAST")
        val twin = LinkedHashMap(storage.get(Storage.AUDIOBOOKS, first.id) as Map<String, Any?>).apply { put("id", "twin"); put("opened", 7) }
        storage.put(Storage.AUDIOBOOKS, "twin", twin)
        books.refreshFolders().let { assertEquals(0, it.fresh.size); assertEquals(1, it.removed) }
        assertEquals(listOf("twin"), books.list().map { it.id })
    }

    // describe('audiobook folders')

    private fun ref(path: String, size: Long = 10): FileRef = FileRef(Hash.of(path), "c://$path", path.substringAfterLast('/'), size, "", 0, path)

    private fun names(group: FolderGroup): List<String> = when (group) {
        is FolderGroup.Single -> listOf(group.file.name)
        is FolderGroup.Tracks -> group.files.map { it.name }
    }

    private fun kind(group: FolderGroup) = if (group is FolderGroup.Single) "single" else "tracks"

    @Test fun joinsDiscFoldersIntoOneBookInDiscOrderAndReadsTheAuthorFromTheFolders() {
        val plan = planAudioFolder(
            listOf("Tolkien/The Hobbit/CD2/01 Riddles.mp3", "Tolkien/The Hobbit/CD1/02 Roast Mutton.mp3", "Tolkien/The Hobbit/CD1/01 An Unexpected Party.mp3", "Tolkien/The Hobbit/CD10/01 End.mp3").map { ref(it) },
        )
        assertEquals(1, plan.size)
        val g = plan[0] as FolderGroup.Tracks
        assertEquals(listOf("Tolkien/The Hobbit", "01 An Unexpected Party.mp3", "02 Roast Mutton.mp3", "01 Riddles.mp3", "01 End.mp3"), listOf(g.dir) + g.files.map { it.name })
        assertEquals("Tolkien", authorFromDir("Tolkien/The Hobbit"))
        assertEquals("", authorFromDir("The Hobbit"))
        assertEquals("Book", bookDirOf(ref("Book/Disc 2/a.mp3")))
        assertEquals("Book", bookDirOf(ref("Book/Vol. 1/a.mp3")))
        assertEquals("Book/Extras", bookDirOf(ref("Book/Extras/a.mp3")))
    }

    @Test fun keepsBigSingleFileBooksInAnAuthorFolderApartAndSmallUntitledFilesTogether() {
        val big = 300L * 1024 * 1024
        val authors = planAudioFolder(listOf(ref("King/11-22-63.mp3", big), ref("King/The Stand.mp3", big), ref("King/It.ogg", big)))
        assertEquals(listOf("single", "single", "single"), authors.map(::kind))
        val chapters = planAudioFolder(listOf(ref("Essays/Introduction.mp3"), ref("Essays/On Rivers.mp3"), ref("Essays/Afterword.mp3")))
        assertEquals(listOf("tracks"), chapters.map(::kind))
    }

    @Test fun makesEachM4bAndEachSubfolderAnAudiobookOfItsOwn() {
        val plan = planAudioFolder(listOf("Myths of Old.m4b", "The Hollows.m4b", "Dune/02 - Two.mp3", "Dune/01 - One.mp3", "Hobbit/Part 1/1.mp3", "Hobbit/Part 1/2.mp3").map { ref(it) })
        assertEquals(
            listOf("Dune: 01 - One.mp3, 02 - Two.mp3", "Hobbit: 1.mp3, 2.mp3", "Myths of Old.m4b", "The Hollows.m4b"),
            plan.map { g -> if (g is FolderGroup.Tracks) "${g.dir}: ${names(g).joinToString(", ")}" else names(g)[0] },
        )
    }

    @Test fun keepsNumberedLooseFilesTogetherAsOneBook() {
        val files = listOf("Chapter 1.mp3", "Chapter 2.mp3", "Chapter 10.mp3").map { ref(it) }
        assertEquals(emptyList<FileRef>(), needsAlbums(files))
        val plan = planAudioFolder(files)
        assertEquals(1, plan.size)
        assertEquals(listOf("Chapter 1.mp3", "Chapter 2.mp3", "Chapter 10.mp3"), (plan[0] as FolderGroup.Tracks).files.map { it.name })
    }

    @Test fun splitsLooseSingleFileBooksByAlbumTagUntaggedOnesStandAlone() {
        val files = listOf("Jane Writer - The Hollows.mp3", "Myths of Old (Unabridged).mp3", "Norse Mythology a.mp3", "Gaiman Norse b.mp3").map { ref(it) }
        assertEquals(4, needsAlbums(files).size)
        val albums = mapOf("c://Norse Mythology a.mp3" to "Norse Mythology", "c://Gaiman Norse b.mp3" to "Norse Mythology ", "c://Myths of Old (Unabridged).mp3" to "Myths of Old")
        val plan = planAudioFolder(files, albums)
        assertEquals(
            listOf("Gaiman Norse b.mp3 + Norse Mythology a.mp3", "Jane Writer - The Hollows.mp3", "Myths of Old (Unabridged).mp3"),
            plan.map { names(it).joinToString(" + ") },
        )
    }

    @Test fun aTrackOnTheNetworkIsNeverTakenIn() {
        // The player opens what a track's address says, a web address too, and an imported backup's records are taken
        // as they are: an https track would stream the book from the network, and nothing may leave the phone unasked.
        // Only files are tracks.
        val storage = MemoryStorage()
        val books = Audiobooks(FakeFiles(mutableMapOf()) { ref(it) }, storage, { 7L })
        storage.put(Storage.AUDIOBOOKS, "web", linkedMapOf(
            "id" to "web", "title" to "Web", "author" to "", "narrator" to "", "marks" to emptyList<Any>(), "hasCover" to false,
            "added" to 1, "opened" to 0, "progress" to 0.0,
            "tracks" to listOf(
                linkedMapOf("uri" to "https://example.com/one.mp3", "name" to "one.mp3", "title" to "One", "durationMs" to -1),
                linkedMapOf("uri" to "c://two.mp3", "name" to "two.mp3", "title" to "Two", "durationMs" to -1),
                linkedMapOf("uri" to "HTTP://example.com/three.mp3", "name" to "three.mp3", "title" to "Three", "durationMs" to -1),
            ),
            "source" to linkedMapOf("kind" to "files"),
        ))
        assertEquals(listOf("c://two.mp3"), books.get("web")!!.tracks.map { it.uri })
    }

}
