package libri.core

import libri.core.reader.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * Code nothing uses, caught before it piles up: every setting the reader can store is read somewhere, and every
 * declaration in the engine, core, the desk tool and the app is named somewhere else in them. A use in a test does not
 * count: code only a test calls is dead in the app. Read as text from the sources, as no app test runs here.
 */
class UnusedCodeTest {
    /** The repository's `native` folder: the working folder under tools/kc.sh, the parent of a module's under Gradle. */
    private val root: File = listOf(File("."), File("..")).first { File(it, "app/src/main").isDirectory }

    /**
     * Every main source file of the four modules, the app's manifest and resources with them (they name classes), each
     * without its comments: a name a comment mentions is not a use.
     */
    private val files: List<Pair<String, String>> by lazy {
        listOf("engine/src/main", "core/src/main", "desk/src/main", "app/src/main").flatMap { dir ->
            File(root, dir).walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
                .map { f -> f.relativeTo(root).invariantSeparatorsPath to f.readText().let { if (f.extension == "kt") withoutComments(it) else it.replace(XML_COMMENT, "") } }
                .toList()
        }
    }

    private val XML_COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    private val code: String by lazy { files.filter { it.first.endsWith(".kt") }.joinToString("\n") { it.second } }

    // ---------- Settings ----------

    /** Settings written only so a later version or a backup has them, which nothing in this version needs to read. */
    private val settingsKeptOnly = setOf("settingsVersion")

    @Test fun everySettingIsReadSomewhere() {
        val fields = AppSettings::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }.map { it.name }
        // A read is `.name`, not a default's (`d.name`, `DEFAULT_SETTINGS.name`: a reset or a parse) and not an assignment.
        val unread = fields.filter { name ->
            name !in settingsKeptOnly && !Regex("""(?<![^\w]d)(?<!DEFAULT_SETTINGS)\.$name\b(?!\s*=[^=])""").containsMatchIn(code)
        }
        assertEquals("settings stored but never read", emptyList<String>(), unread)
    }

    // ---------- Declarations ----------

    /**
     * Declared and never named, on purpose: the element names the parsers know (a name's number is its place in that
     * list), a stored mode's value, the fakes every module's tests share, and the old app's ink filter, which the ink
     * shader follows step by step (Shaders.kt).
     */
    private val keptUnnamed = setOf(
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:VAR",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:DFN",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:ABBR",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:MEDIA",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:CHARSET",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:HTTP_EQUIV",
        "engine/src/main/kotlin/libri/engine/xml/Name.kt:DIR",
        "core/src/main/kotlin/libri/core/platform/MemoryStorage.kt:MemoryStorage",
        "engine/src/main/kotlin/libri/engine/io/ByteSource.kt:ArraySource",
        "core/src/main/kotlin/libri/core/reader/Inks.kt:inkFilter",
    )

    /** A declaration at the start of a line: its modifiers and annotations, its kind, a receiver, its name. */
    private val declaration = Regex(
        """^\s*(?:(?:@\w+(?:\([^)]*\))?|private|internal|public|protected|inline|operator|infix|tailrec|data|enum|sealed|abstract|open|lateinit|const|inner|value|annotation|suspend)\s+)*""" +
            """(fun|class|object|val|var|interface)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?([A-Za-z_]\w*)""",
    )

    /**
     * A name declared N times must be seen more than N times: a function declared in two classes and called nowhere is
     * seen twice, both times where it is declared.
     */
    @Test fun everyDeclarationIsNamedSomewhereElse() {
        val uses = HashMap<String, Int>()
        for ((_, text) in files) for (m in Regex("""\b[A-Za-z_]\w*\b""").findAll(text)) uses.merge(m.value, 1, Int::plus)
        class Declared(val path: String, val line: Int, val name: String)
        val declared = ArrayList<Declared>()
        for ((path, text) in files) {
            if (!path.endsWith(".kt")) continue
            text.lineSequence().forEachIndexed { i, line ->
                if (Regex("""\boverride\b""").containsMatchIn(line)) return@forEachIndexed
                val name = declaration.find(line)?.groupValues?.get(2) ?: return@forEachIndexed
                if (name.length < 2 || name == "main") return@forEachIndexed
                declared += Declared(path, i + 1, name)
            }
        }
        val times = declared.groupingBy { it.name }.eachCount()
        val unused = declared
            .filter { "${it.path}:${it.name}" !in keptUnnamed && (uses[it.name] ?: 0) <= times.getValue(it.name) }
            .map { "${it.path}:${it.line} ${it.name}" }
        assertEquals("declared but never named beyond where it is declared", emptyList<String>(), unused)
    }
}

/**
 * Kotlin text with its comments taken out and its strings and characters kept as they are (a URL's // is no comment).
 * A comment's line breaks stay, so a line number in it is the source's.
 */
internal fun withoutComments(s: String): String {
    val out = StringBuilder(s.length)
    var i = 0
    fun skipTo(end: Int, keep: Boolean) {
        val e = if (end < 0) s.length else end
        if (keep) out.append(s, i, e) else for (k in i until e) if (s[k] == '\n') out.append('\n')
        i = e
    }
    while (i < s.length) {
        val c = s[i]
        when {
            s.startsWith("\"\"\"", i) -> skipTo(s.indexOf("\"\"\"", i + 3).let { if (it < 0) -1 else it + 3 }, keep = true)
            c == '"' -> {
                var j = i + 1
                while (j < s.length && s[j] != '"' && s[j] != '\n') j += if (s[j] == '\\') 2 else 1
                skipTo(minOf(j + 1, s.length), keep = true)
            }
            c == '\'' && i + 2 < s.length -> skipTo(s.indexOf('\'', i + if (s[i + 1] == '\\') 3 else 2).let { if (it < 0) -1 else it + 1 }, keep = true)
            s.startsWith("//", i) -> skipTo(s.indexOf('\n', i), keep = false)
            s.startsWith("/*", i) -> skipTo(s.indexOf("*/", i + 2).let { if (it < 0) -1 else it + 2 }, keep = false)
            else -> { out.append(c); i++ }
        }
    }
    return out.toString()
}
