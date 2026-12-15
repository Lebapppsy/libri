package libri.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Which part of the app may reach which: the packages beneath the screens never name one, so a change in a screen cannot
 * break what the screens stand on. Read as text from the app's sources, as no app test runs here; a name in a comment is
 * not a use, and an import, a name spelled out and one inside a string all are.
 */
class PackageRuleTest {
    /** The repository's `native` folder: the working folder under tools/kc.sh, the parent of a module's under Gradle. */
    private val root: File = listOf(File("."), File("..")).first { File(it, "app/src/main").isDirectory }

    /** The app's packages that are not screens and are beneath them: the screens use them, the shell starts them. */
    private val beneath = listOf("kit", "platform", "page", "ink", "audio", "shell", "shared", "store")

    /**
     * The screens they may name, each by the file that names it: the shelf, the one exception. The shell pushes it at start
     * and tells it of a book sent from another app and of the app come to the front. (The pairing card, which a new window
     * calls off when its old window went with a pairing on it, sets the shell's App.windowMade instead of being named.)
     */
    private val allowed = setOf(
        "app/src/main/kotlin/libri/app/shell/MainActivity.kt: libri.app.screens.library.LibraryScreen",
    )

    /** A name under the screens' package: a class, a package with `.*`, or a member spelled out with them. */
    private val screen = Regex("""\blibri\.app\.screens(?:\.\w+)*(?:\.\*)?""")

    @Test fun nothingBeneathTheScreensNamesOne() {
        val named = beneath.flatMap { pkg ->
            val folder = File(root, "app/src/main/kotlin/libri/app/$pkg")
            assertTrue("no package $pkg in the app", folder.isDirectory)
            folder.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
                val path = f.relativeTo(root).invariantSeparatorsPath
                screen.findAll(withoutComments(f.readText())).map { "$path: ${it.value}" }
            }.toList()
        }.toSet()
        assertEquals("a screen named beneath the screens", emptyList<String>(), (named - allowed).sorted())
        assertEquals("allowed, and no longer named: take it off the list", emptyList<String>(), (allowed - named).sorted())
    }
}
