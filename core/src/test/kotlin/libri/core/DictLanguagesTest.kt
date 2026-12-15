package libri.core

import libri.core.dict.DEFINITION_LANGUAGES
import libri.core.dict.baseLanguage
import libri.core.dict.definitionSites
import libri.core.dict.definitionsWiki
import libri.core.dict.FetchResult
import libri.core.dict.dexonlineMarkup
import libri.core.dict.languageName
import libri.core.dict.languageSlice
import libri.core.dict.lookupDexonline
import libri.core.dict.pageLanguage
import libri.core.dict.parseDictLanguages
import libri.core.dict.parseWiktionaryPage
import libri.core.dict.tickedLanguages
import libri.core.dict.toggleLanguage
import libri.core.dict.wikiName
import libri.core.reader.DEFAULT_SETTINGS
import libri.core.reader.parseBest
import libri.core.reader.parseSettings
import libri.core.util.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test/dict-languages.test.ts: the languages and their Wiktionaries. Left out: the content policy of the old shell
 * (Addresses.kt), and the case that drives the lookup (createLookup), which is the app's (app/reader/Lookup.kt).
 */
class DictLanguagesTest {
    @Test fun readsTheNewerSitesRussianZnachenieListsPolishFieldsGreekBulletsChineseInEitherScript() {
        val ru = "<section><h1 id=\"Русский\">Русский</h1><section><h3 id=\"Семантические_свойства\">Семантические свойства</h3><section><h4 id=\"Значение\">Значение</h4><ol><li>животное</li></ol></section><section><h4 id=\"Синонимы\">Синонимы</h4><ol><li>пёс</li></ol></section></section></section>"
        val ruEntry = parseWiktionaryPage(ru, pageLanguage("ru", "ru"))
        assertEquals(listOf("Значение"), ruEntry?.parts?.map { it.partOfSpeech })
        val pl = "<section><h2 id=\"dog_(język_angielski)\">dog (język angielski)</h2><dl><dt>wymowa:</dt><dd><span class=\"IPA\">dɒɡ</span></dd></dl><dl><dt>znaczenia:</dt><dd></dd></dl><p><i>rzeczownik</i></p><dl><dd>(1.1) pies</dd><dd>(1.2) samiec</dd></dl><dl><dt>odmiana:</dt><dd>dogs</dd></dl></section>"
        val plEntry = parseWiktionaryPage(pl, pageLanguage("pl", "en"))
        assertEquals("rzeczownik", plEntry?.parts?.get(0)?.partOfSpeech)
        assertEquals(listOf("pies", "samiec"), plEntry?.parts?.get(0)?.senses?.map { it.definition })
        assertEquals(listOf("dɒɡ"), plEntry?.ipa)
        val el = "<section><h2 id=\"Αγγλικά_(en)\">Αγγλικά (en)</h2><section><h3 id=\"Ουσιαστικό\">Ουσιαστικό</h3><p>dog</p><ul><li>σκύλος</li></ul><section><h4 id=\"Εκφράσεις\">Εκφράσεις</h4><ul><li>x</li></ul></section></section></section>"
        assertEquals(listOf(1), parseWiktionaryPage(el, pageLanguage("el", "en"))?.parts?.map { it.senses.size })
        // A page in simplified characters ("法语", "词源"), where the table holds traditional ones.
        val zh = "<section><h2 id=\"法语\">法语</h2><section><h3 id=\"词源\">词源</h3><p>拉丁语</p></section><section><h3 id=\"名词\">名词</h3><ol><li>狗</li></ol></section><section><h3 id=\"参考资料\">参考资料</h3><ol><li>x</li></ol></section></section>"
        val zhEntry = parseWiktionaryPage(zh, pageLanguage("zh", "fr"))
        assertEquals(listOf("名词"), zhEntry?.parts?.map { it.partOfSpeech })
        assertEquals(listOf("拉丁语"), zhEntry?.etymology)
    }

    @Test fun findsALanguageSectionByItsIdALevel1OneAndGermansWordLanguage() {
        fun page(h: String, id: String, body: String) = "<section><$h id=\"$id\">${id.replace('_', ' ')}</$h>$body</section>"
        assertTrue(languageSlice(page("h2", "Norwegian_Bokmål", "<p>x</p>"), "Norwegian Bokmål")!!.contains("Norwegian_Bokmål"))
        assertTrue(languageSlice(page("h2", "Hund_(Deutsch)", "<p>x</p>"), "Deutsch")!!.contains("Hund_(Deutsch)"))
        assertTrue(languageSlice(page("h1", "Português", "<p>x</p>"), "Português")!!.contains("Português"))
    }

    @Test fun readsSensesFromANumberedListANumberedDefinitionListOrAfterBedeutungen() {
        val fr = "<section><h2 id=\"Français\">Français</h2><section><h3 id=\"Nom_commun\">Nom commun</h3><p>chien</p><ol><li>Mammifère.</li><li>Personne.</li></ol></section></section>"
        assertEquals(listOf("Mammifère.", "Personne."), parseWiktionaryPage(fr, pageLanguage("fr", "fr"))?.parts?.get(0)?.senses?.map { it.definition })
        val es = "<section><h2 id=\"Español\">Español</h2><section><h3 id=\"Sustantivo_masculino_1\">Sustantivo masculino 1</h3><p>perro</p><dl><dt>1</dt><dd>Mamífero. <ul><li>Uso: x</li></ul></dd><dt>2</dt><dd>Pinza.</dd></dl></section></section>"
        val esEntry = parseWiktionaryPage(es, pageLanguage("es", "es"))
        assertEquals("Sustantivo masculino", esEntry?.parts?.get(0)?.partOfSpeech)
        assertEquals(listOf("Mamífero.", "Pinza."), esEntry?.parts?.get(0)?.senses?.map { it.definition })
        val de = "<section><h2 id=\"Hund_(Deutsch)\">Hund (Deutsch)</h2><section><h3 id=\"Substantiv,_m\">Substantiv, m</h3><p>Bedeutungen:</p><dl><dd>[1] Haustier</dd><dd>[2] Schimpfwort</dd></dl></section></section>"
        assertEquals(listOf("Haustier", "Schimpfwort"), parseWiktionaryPage(de, pageLanguage("de", "de"))?.parts?.get(0)?.senses?.map { it.definition })
        // A references list is not a sense list.
        val refs = "<section><h2 id=\"Français\">Français</h2><section><h3 id=\"Références\">Références</h3><ol class=\"references\"><li>x</li></ol></section></section>"
        assertNull(parseWiktionaryPage(refs, pageLanguage("fr", "fr")))
    }

    @Test fun namesALanguageAsEachWiktionaryHeadsIt() {
        assertEquals("fr", baseLanguage("fr-CA"))
        assertEquals("", baseLanguage(""))
        assertEquals("French", languageName("fr", "en"))
        assertEquals("Français", languageName("fr", "fr"))
        assertEquals("Inglés", languageName("en", "es"))
        assertEquals("Português", languageName("pt", "pt"))
        assertEquals("Wiktionnaire (CC BY-SA)", wikiName("fr"))
    }

    @Test fun asksTheBookLanguagesOwnWiktionaryOnAutoTheOnePickedOtherwiseAndEnglishForTheRest() {
        assertEquals("fr", definitionsWiki("auto", "fr-FR"))
        assertEquals("ro", definitionsWiki("auto", "ro"))
        assertEquals("ja", definitionsWiki("auto", "ja"))
        assertEquals("zh", definitionsWiki("auto", "zh-TW"))
        assertEquals("en", definitionsWiki("auto", "hi"))
        assertEquals("en", definitionsWiki("auto", ""))
        assertEquals("es", definitionsWiki("es", "fr"))
        assertEquals("en", definitionsWiki("en", "fr"))
        assertEquals("auto", parseSettings(null).dictLanguage)
        assertEquals("de", parseSettings(mapOf("dictLanguage" to "de")).dictLanguage)
        assertEquals("auto", parseSettings(mapOf("dictLanguage" to "xx")).dictLanguage)
    }

    @Test fun offersChineseJapaneseAndMore() {
        assertEquals("en", DEFINITION_LANGUAGES[0])
        for (code in listOf("zh", "ja", "ko", "ru", "uk", "pl", "cs", "sv", "fi", "el", "tr", "fr", "de", "es", "it", "pt", "nl", "ro")) {
            assertTrue(code, code in DEFINITION_LANGUAGES)
        }
        // Each site's own way of heading a language.
        assertEquals("英語", pageLanguage("ja", "en").heading)
        assertEquals("朝鮮語", pageLanguage("ja", "ko").heading)
        assertEquals("英語", pageLanguage("zh", "en").heading)
        assertEquals("język angielski", pageLanguage("pl", "en").heading.lowercase())
        assertEquals("Νέα ελληνικά", pageLanguage("el", "el").heading)
        assertEquals("Русский", pageLanguage("ru", "ru").heading)
        assertEquals("ウィクショナリー (CC BY-SA)", wikiName("ja"))
    }
}

/** test/settings-pages.test.ts: the languages you read, looking up kept, and Run Libri Run's best (the page drawn is the app's). */
class DictionarySettingsTest {
    @Test fun parsesAKeptListKnownLanguagesOnceEachInTheDictionarysOrderNothingUsableIsNone() {
        assertEquals(listOf("en", "fr", "ro"), parseDictLanguages(listOf("ro", "en", "ro", "xx", "fr-CA", 7)))
        assertNull(parseDictLanguages(emptyList<Any>()))
        assertNull(parseDictLanguages("en"))
        assertEquals(listOf("en", "de"), parseSettings(mapOf("dictLanguages" to listOf("de", "en"))).dictLanguages)
        assertNull(parseSettings(emptyMap<String, Any?>()).dictLanguages)
    }

    @Test fun startsWithEnglishAndTheLibrarysLanguagesThatHaveADictionaryALanguageInUseStaysTicked() {
        assertEquals(listOf("en", "ro"), tickedLanguages(null, listOf("ro", "ro-RO", "hu")))
        assertEquals(listOf("en"), tickedLanguages(null, emptyList()))
        assertEquals(listOf("fr"), tickedLanguages(listOf("fr"), listOf("ro")))
        // In the dictionary's order: English, then by name (French before German).
        assertEquals(listOf("fr", "de"), tickedLanguages(listOf("fr"), emptyList(), "de"))
    }

    @Test fun ticksAndUnticksTheLastOneStayingTicked() {
        assertEquals(listOf("en", "ro"), toggleLanguage(listOf("en"), "ro", true))
        assertEquals(listOf("ro"), toggleLanguage(listOf("en", "ro"), "en", false))
        assertEquals(listOf("ro"), toggleLanguage(listOf("ro"), "ro", false))
    }

    @Test fun saysWhereEachLanguagesMeaningsComeFromAsTheLookupAsks() {
        assertEquals(listOf("en.wiktionary.org"), definitionSites("en"))
        assertEquals(listOf("dexonline.ro", "ro.wiktionary.org"), definitionSites("ro"))
        assertEquals(listOf("fr.wiktionary.org"), definitionSites("fr"))
    }

    @Test fun canTurnLookingUpOffOnToBeginWithKept() {
        assertTrue(DEFAULT_SETTINGS.lookUpWords)
        assertTrue(parseSettings(emptyMap<String, Any?>()).lookUpWords)
        assertFalse(parseSettings(mapOf("lookUpWords" to false)).lookUpWords)
    }

    @Test fun runLibriRunsBestIsAWholeNumberOf0OrMore() {
        assertEquals(1204, parseBest(1204))
        assertEquals(12, parseBest(12.9))
        assertEquals(0, parseBest(-3))
        assertEquals(0, parseBest("99"))
        assertEquals(0, parseBest(Double.NaN))
        assertEquals(0, parseBest(Double.POSITIVE_INFINITY))
        assertEquals(347, parseSettings(mapOf("runLibriRunBest" to 347)).runLibriRunBest)
        assertEquals(0, parseSettings(emptyMap<String, Any?>()).runLibriRunBest)
    }
}

/** test/dict-render.test.ts, "dexonline.ro": its answer as one block, and the word asked for. */
class DexonlineTest {
    @Test fun readsDexonlinesAnswerOneDefinitionPerDictionary() {
        val json = mapOf(
            "definitions" to listOf(
                mapOf("sourceName" to "DEX '09", "htmlRep" to "<b>CASĂ</b> Clădire de locuit."),
                mapOf("sourceName" to "DEX '09", "htmlRep" to "<b>CASĂ</b> again"),
                mapOf("sourceName" to "NODEX <x>", "htmlRep" to "<i>casă</i> s. f."),
                mapOf("sourceName" to "MDA2", "htmlRep" to ""),
            ),
        )
        val html = dexonlineMarkup(json) ?: ""
        assertEquals(3, html.split("<dt>").size)
        assertTrue(html.contains("NODEX &lt;x&gt;"))
        assertFalse(html.contains("again"))
        assertNull(dexonlineMarkup(mapOf("definitions" to emptyList<Any>())))
        assertNull(dexonlineMarkup(null))
        val asked = ArrayList<String>()
        val entry = lookupDexonline("Casă") { url, _, _ ->
            asked.add(url)
            FetchResult(200, Json.write(json))
        }
        assertEquals("https://dexonline.ro/definitie/cas%C4%83/json", asked[0])
        assertEquals("dexonline.ro", entry?.source)
    }
}
