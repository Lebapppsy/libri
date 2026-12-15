package libri.app.screens.settings

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import libri.app.kit.ChoiceBoxes
import libri.app.kit.Confirm
import libri.app.kit.FlowRow
import libri.app.kit.Icon
import libri.app.kit.Key
import libri.app.kit.Label
import libri.app.kit.Menu
import libri.app.kit.SmallBox
import libri.app.kit.Strings
import libri.app.kit.TickChip
import libri.app.kit.Tokens
import libri.app.platform.Translation
import libri.core.dict.BUILT_IN_LANGUAGE
import libri.core.dict.DEFINITION_LANGUAGES
import libri.core.dict.baseLanguage
import libri.core.dict.definitionSites
import libri.core.dict.languageChoices
import libri.core.dict.languageName
import libri.core.dict.tickedLanguages
import libri.core.dict.toggleLanguage
import libri.core.dict.translationLanguageName
import java.util.Locale

private fun nameAndControl(context: Context, name: String, control: View): LinearLayout =
    LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Tokens.dp(context, Tokens.TOUCH)
        addView(Label(context, Tokens.BODY).apply { text = name }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(control)
    }

/** Two joined choice boxes. `secondOn` is read at each tap, so they stay right when the page is not drawn again after a pick. */
private fun twoChoices(context: Context, first: String, second: String, secondOn: () -> Boolean, pick: (second: Boolean) -> Unit): ChoiceBoxes =
    ChoiceBoxes(context, 2).apply {
        show(listOf(ChoiceBoxes.Choice(first), ChoiceBoxes.Choice(second)))
        selected = if (secondOn()) 1 else 0
        onPick { i -> if ((i == 1) != secondOn()) pick(i == 1) }
    }

/**
 * Dictionary, the online lookup (Dexonline and Wiktionary): on or off, the language definitions are shown in, the
 * languages read as chips, and the sites each ticked language asks.
 */
class DictionaryPage : SettingsPage(Strings.Settings.DICTIONARY) {
    /** The languages of the library's books, for the first ticks. */
    private var libraryLanguages: List<String> = emptyList()
    private var more = false

    override fun start() {
        // Only which languages are ticked at first: a library that cannot be read ticks none, and the page still shows.
        app.threads.load({ runCatching { app.library.books().map { baseLanguage(it.language) }.filter { it.isNotEmpty() }.distinct() }.getOrDefault(emptyList()) }) {
            libraryLanguages = it
            render()
        }
    }

    override fun fill(context: Context) {
        val s = app.settings
        val w = Strings.Settings
        val ticked = tickedLanguages(s.dictLanguages, libraryLanguages, s.dictLanguage)
        val oneLanguage = s.dictLanguage != "auto"

        // Off, no selection is sent to the dictionary sites.
        heading(w.LOOK_UP)
        add(twoChoices(context, w.ON, w.OFF, { !app.settings.lookUpWords }) { off -> update(app.settings.copy(lookUpWords = !off), inPlace = true) })

        heading(w.DEFINITIONS_IN)
        add(twoChoices(context, w.BOOK_LANGUAGE, w.ONE_LANGUAGE, { app.settings.dictLanguage != "auto" }) { one ->
            update(app.settings.copy(dictLanguage = if (one) ticked.firstOrNull() ?: "en" else "auto"))
        })
        if (oneLanguage) {
            val pill = SmallBox(context, nameOf(s.dictLanguage), Icon.ChevronDown)
            pill.contentDescription = w.definitionsIn(nameOf(s.dictLanguage))
            pill.onTap {
                val menu = Menu(context)
                for (code in ticked) menu.item(nameOf(code), checked = code == app.settings.dictLanguage) {
                    if (code != app.settings.dictLanguage) update(app.settings.copy(dictLanguage = code))
                }
                menu.show(pill)
            }
            add(nameAndControl(context, w.LANGUAGE, pill), Tokens.S3)
        }

        heading(w.LANGUAGES_READ)
        // The ticked first, then the most read, a few unless the full list is shown.
        val order = MOST_READ + DEFINITION_LANGUAGES.filter { it !in MOST_READ }
        val unticked = order.filter { it !in ticked && it in DEFINITION_LANGUAGES }
        val shown = if (more) ticked + unticked else ticked + unticked.take(maxOf(0, CHIPS_BEFORE_MORE - ticked.size))
        val chips = FlowRow(context)
        for (code in shown) {
            chips.addView(TickChip(context, nameOf(code)).apply {
                on = code in ticked
                onTap { tick(ticked, code, code !in ticked) }
            })
        }
        if (shown.size < DEFINITION_LANGUAGES.size) {
            chips.addView(TickChip(context, w.MORE, more = true).apply {
                contentDescription = w.MORE_LANGUAGES
                onTap { more = true; render() }
            })
        }
        add(chips)

        heading(w.SOURCES)
        for (code in ticked) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(Label(context, Tokens.BODY).apply { text = nameOf(code) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Label(context, Tokens.SMALL, muted = true).apply { text = definitionSites(code).joinToString(", "); gravity = Gravity.END },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
            add(row, Tokens.S3)
        }
    }

    /** A language ticked or not; unticking the one language in use moves to the first still ticked. */
    private fun tick(ticked: List<String>, code: String, on: Boolean) {
        val s = app.settings
        val next = toggleLanguage(ticked, code, on)
        val language = if (!on && s.dictLanguage == code) next.firstOrNull() ?: "en" else s.dictLanguage
        update(s.copy(dictLanguages = next, dictLanguage = if (language in next || language == "auto") language else "auto"))
    }

    private fun nameOf(code: String): String = languageName(code, "en")

    private companion object {
        /** The chips' order after the ticked ones: the languages most read first. */
        val MOST_READ = listOf("en", "fr", "de", "it", "es", "nl", "el", "pt", "ro", "ru", "pl", "sv", "fi", "cs", "uk", "tr", "zh", "ja", "ko")
        const val CHIPS_BEFORE_MORE = 8
    }
}

/**
 * Translation (ML Kit, on the phone): the language selections are translated into, the languages on the phone with a
 * way to delete each, and the credit ML Kit's guidelines ask for.
 */
class TranslationPage : SettingsPage(Strings.Settings.TRANSLATION) {
    private var translation: Translation? = null
    /** The languages ML Kit translates and those on the phone, once it has said; null while it is asked. */
    private var languages: List<String>? = null
    private var downloaded: List<String>? = null
    private var failed = false

    override fun start() = ask()

    private fun ask() {
        val t = translation ?: runCatching { Translation(app) }.getOrNull().also { translation = it }
        if (t == null) { failed = true; return }
        try {
            languages = t.languages()
            t.downloaded({ list -> downloaded = list; render() }, { failed = true; render() })
        } catch (e: Exception) {
            failed = true
        }
    }

    override fun fill(context: Context) {
        val w = Strings.Settings
        val all = languages
        val onPhone = downloaded
        if (failed) {
            heading(w.TRANSLATION)
            add(Label(context, Tokens.BODY, muted = true).apply { text = w.TRANSLATION_CANNOT })
            quiet(w.TRANSLATION_CREDIT)
            return
        }
        heading(w.TRANSLATE_TO)
        if (all == null || onPhone == null) {
            add(Label(context, Tokens.BODY, muted = true).apply { text = w.LOOKING })
            return
        }
        val to = app.settings.translateTo.takeIf { it in all } ?: ""
        val pill = SmallBox(context, if (to.isEmpty()) w.PICK_LANGUAGE else nameOf(to), Icon.ChevronDown)
        pill.contentDescription = if (to.isEmpty()) "${w.TRANSLATE_TO}: ${w.PICK_LANGUAGE}" else w.translateTo(nameOf(to))
        pill.onTap {
            val menu = Menu(context)
            for (code in languageChoices(all, Locale.getDefault().toLanguageTag(), ::nameOf)) {
                menu.item(nameOf(code), checked = code == to) { if (code != to) update(app.settings.copy(translateTo = code)) }
            }
            menu.show(pill)
        }
        add(nameAndControl(context, w.SELECTIONS_INTO, pill))

        heading(w.ON_THIS_PHONE)
        for (code in listOf(BUILT_IN_LANGUAGE) + onPhone.filter { it != BUILT_IN_LANGUAGE }) {
            val end: View = if (code == BUILT_IN_LANGUAGE) Label(context, Tokens.SMALL, muted = true).apply { text = w.INSIDE_APP }
                else Key(context, Icon.Trash, w.deleteNamed(nameOf(code))).apply { onTap { remove(code) } }
            add(nameAndControl(context, nameOf(code), end))
        }
        quiet(w.TRANSLATION_CREDIT)
    }

    private fun remove(language: String) {
        val w = Strings.Settings
        val name = nameOf(language)
        Confirm(host, "${w.deleteLanguage(name)}\n\n${w.deleteLanguageText(name)}", w.DELETE, w.CANCEL).show { yes ->
            if (!yes) return@show
            val t = translation ?: return@show
            t.remove(language, { downloaded = null; ask(); render() }, { message -> toast(message) })
        }
    }

    override fun onDestroy() {
        translation?.close()
        translation = null
    }

    private fun nameOf(code: String): String = translationLanguageName(code) { languageName(it, "en") }
}
