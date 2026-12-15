package libri.core

import libri.core.dict.FetchLike
import libri.core.dict.FetchResult
import libri.core.dict.RichEntry
import libri.core.dict.WiktionaryEntry
import libri.core.dict.WiktionarySense
import libri.core.dict.entryLinkWord
import libri.core.dict.formBase
import libri.core.dict.lookupOrder
import libri.core.dict.lookupWiktionary
import libri.core.dict.parseWiktionary
import libri.core.dict.parseWiktionaryPage
import libri.core.dict.richMarkup
import libri.core.dict.wiktionaryMarkup
import libri.core.util.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/*
 * The Wiktionary cases of test/dict-render.test.ts. Left out: what renderDefinition does to the markup (links made
 * cross-references, scripts and attributes dropped), which is the dictionary card's (app/reader/DictionaryCard.kt);
 * here the markup itself is checked.
 */

private val SAMPLE = mapOf(
    "en" to listOf(
        mapOf(
            "partOfSpeech" to "Noun",
            "language" to "English",
            "definitions" to listOf(
                mapOf(
                    "definition" to "<span>(chiefly US)</span> Flat land along a <a rel=\"mw:WikiLink\" href=\"/wiki/river\" title=\"river\">river</a>, often of <a href=\"/wiki/alluvial#English\">alluvial</a> <a href=\"/wiki/Appendix:Glossary\">deposits</a>.<script>x()</script>",
                    "examples" to listOf("It had <b>bottomlands</b> and river access."),
                ),
                mapOf("definition" to ""),
            ),
        ),
    ),
    "fr" to listOf(mapOf("partOfSpeech" to "Nom", "definitions" to listOf(mapOf("definition" to "pas ici")))),
)

class WiktionaryTest {
    @Test fun keepsEnglishEntriesWithTheirExamples() {
        val entries = parseWiktionary(SAMPLE)
        assertEquals(1, entries.size)
        assertEquals(1, entries[0].senses.size)
        val html = wiktionaryMarkup(entries)
        assertTrue(html.contains("Noun"))
        assertTrue(html.contains("<i>It had <b>bottomlands</b> and river access.</i>"))
        assertFalse(html.contains("pas ici"))
    }

    @Test fun triesTheWordInLowerCaseThenAsSelectedAndSaysWhenItIsNotThere() {
        val asked = ArrayList<String>()
        val fetch = FetchLike { url, _, _ ->
            asked.add(url.substringAfter("/definition/"))
            val found = url.contains("/definition/bottomland")
            FetchResult(if (found) 200 else 404, Json.write(SAMPLE))
        }
        assertEquals("Noun", lookupWiktionary("Bottomland", fetch)?.get(0)?.partOfSpeech)
        // Lower case first: a word at the start of a sentence gets the common word.
        assertEquals(listOf("bottomland?redirect=true"), asked)
        assertNull(lookupWiktionary("zzqx", fetch))
        try {
            lookupWiktionary("x", { _, _, _ -> throw IOException("offline") })
            fail("no error")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }
    }

    @Test fun showsEachPartOfSpeechOnceWithAllItsSenses() {
        val html = wiktionaryMarkup(
            listOf(
                WiktionaryEntry("Symbol", listOf(WiktionarySense("one", emptyList()))),
                WiktionaryEntry("Letter", listOf(WiktionarySense("two", emptyList()))),
                WiktionaryEntry("Symbol", listOf(WiktionarySense("three", emptyList()))),
            ),
        )
        assertEquals(2, html.split("<dt>Symbol</dt>").size)
        assertTrue(html.indexOf("one") < html.indexOf("three"))
        assertTrue(html.indexOf("three") < html.indexOf("two"))
    }

    @Test fun prefersTheCommonWordKeepsNamesAndAcronyms() {
        assertEquals(listOf("celestial", "Celestial"), lookupOrder("Celestial"))
        assertEquals(listOf("river"), lookupOrder("river"))
        assertEquals(listOf("NASA", "nasa"), lookupOrder("NASA"))
        assertEquals(listOf("i", "I"), lookupOrder("I"))
    }
}

class WiktionaryPageTest {
    // A made-up page in Parsoid's shape (one <section> per heading); not real Wiktionary text.
    private val page =
        "<section><h2 id=\"English\">English</h2>" +
            "<section><h3>Etymology</h3><p>From <i><a href=\"./river#English\">river</a></i> + <i><a href=\"./flat#English\">flat</a></i>.</p></section>" +
            "<section><h3>Pronunciation</h3><ul><li>(UK)<ul><li>(Received Pronunciation) IPA<sup>(key)</sup>: <span class=\"IPA\">/ˈrɪvəflæt/</span></li></ul></li><li>IPA<sup>(key)</sup>: <span class=\"IPA\">/ˈrɪvəflæt/</span>, <span class=\"IPA\">/ˈrɪvɚflæt/</span></li></ul></section>" +
            "<section><h3>Noun</h3><p><b>riverflat</b> (<i>plural</i> riverflats)</p>" +
            "<ol><li>Level ground beside a <a href=\"./river\">river</a>.<sup class=\"reference\">[1]</sup>" +
            "<dl><dd><span class=\"h-usage-example\">The cattle grazed the riverflat.</span></dd>" +
            "<dd><span class=\"nyms synonym\">Synonyms: <a href=\"./bottomland\">bottomland</a></span></dd></dl>" +
            "<ul><li>A long quotation that is left out.</li></ul></li>" +
            "<li><style>.x{}</style></li></ol></section></section>" +
            "<section><h2 id=\"Dutch\">Dutch</h2><section><h3>Noun</h3><ol><li>niet hier</li></ol></section></section>"

    @Test fun readsEtymologyPronunciationSensesExamplesAndSynonymsOfTheEnglishEntryOnly() {
        val entry = parseWiktionaryPage(page)
        assertEquals(listOf("/ˈrɪvəflæt/", "/ˈrɪvɚflæt/"), entry?.ipa)
        assertEquals(1, entry?.etymology?.size)
        // One clean line per accent: no sub-list repeated, no (key), no "IPA".
        assertEquals(listOf("(Received Pronunciation) /ˈrɪvəflæt/", "/ˈrɪvəflæt/, /ˈrɪvɚflæt/"), entry?.pronunciation)
        assertEquals(listOf("Noun"), entry?.parts?.map { it.partOfSpeech })
        assertEquals(1, entry?.parts?.get(0)?.senses?.size)
        val html = richMarkup(entry ?: RichEntry(emptyList(), emptyList(), emptyList(), emptyList()))
        assertTrue(html.contains("Origin"))
        // Labeled sections: the parts of speech first, then pronunciation and origin.
        assertTrue(html.indexOf("<dt>Noun</dt>") < html.indexOf("<dt>Pronunciation</dt>"))
        assertTrue(html.indexOf("<dt>Pronunciation</dt>") < html.indexOf("<dt>Origin</dt>"))
        // The senses in the first list; pronunciation and origin in a second, which the compact popup leaves for "More".
        assertTrue(html.contains("</dl><dl><dt>Pronunciation</dt>"))
        assertTrue(html.contains("/ˈrɪvɚflæt/"))
        // The links stay, for the card to make cross-references of.
        assertTrue(html.contains("<a href=\"./flat#English\">flat</a>"))
        assertTrue(html.contains("The cattle grazed the riverflat."))
        assertTrue(html.contains("<a href=\"./bottomland\">bottomland</a>"))
        assertFalse(html.contains("quotation"))
        assertFalse(html.contains("[1]"))
        assertFalse(html.contains("niet hier"))
        assertNull(parseWiktionaryPage("<section><h2>Dutch</h2></section>"))
    }
}

/** A word of another language in a book ("honig", German, in an English book). */
class WiktionaryAnyLanguageTest {
    @org.junit.Test fun findsAWordInWhateverLanguageWiktionaryHasIt() {
        val fetch = libri.core.dict.FetchLike { url, _, _ ->
            if (url.contains("/Honig")) libri.core.dict.FetchResult(200, """{"de":[{"partOfSpeech":"Noun","language":"German","definitions":[{"definition":"honey"}]}]}""")
            else libri.core.dict.FetchResult(404, "")
        }
        val found = libri.core.dict.lookupWiktionaryAnyLanguage("Honig", fetch, skip = setOf("en"))
        org.junit.Assert.assertEquals("de", found?.first)
        org.junit.Assert.assertEquals("honey", found?.second?.first()?.senses?.first()?.definition)
        org.junit.Assert.assertNull(libri.core.dict.lookupWiktionaryAnyLanguage("Honig", fetch, skip = setOf("en", "de")))
    }

    @Test fun aLinkToAnotherEntryGivesItsWordAndOthersNone() {
        // A tap on "gemstone" looks up the singular.
        assertEquals("gemstone", entryLinkWord("/wiki/gemstone#English"))
        assertEquals("river", entryLinkWord("./river"))
        assertEquals("ice cream", entryLinkWord("/wiki/ice_cream"))
        assertEquals("café", entryLinkWord("./caf%C3%A9#French"))
        assertNull("an appendix", entryLinkWord("/wiki/Appendix:Glossary"))
        assertNull("another wiki", entryLinkWord("//en.wikipedia.org/wiki/Gemstone"))
        assertNull("the web", entryLinkWord("https://example.org/"))
        assertNull("a broken escape", entryLinkWord("./caf%C3%A"))
        assertNull(entryLinkWord("/wiki/"))
    }

    @Test fun aPageWithOnlyARhymeGivesNoSound() {
        // "coughs": its page's Pronunciation has "Rhymes: -ɒfs" alone, marked as IPA; the card showed "-ɒfs" as its sound.
        val page = "<section><h2 id=\"English\">English</h2>" +
            "<section><h3>Pronunciation</h3><ul><li>Rhymes: <a href=\"/wiki/Rhymes:English/%C9%92fs\"><span class=\"IPA\">-ɒfs</span></a></li></ul></section>" +
            "<section><h3>Noun</h3><ol><li><span class=\"form-of-definition\">plural of <span class=\"form-of-definition-link\"><a href=\"./cough#English\">cough</a></span></span></li></ol></section></section>"
        val fetch = FetchLike { _, _, _ -> FetchResult(200, page) }
        val found = libri.core.dict.lookupWiktionaryPage("coughs", fetch, 1000, libri.core.dict.ENGLISH)
        assertEquals("", found?.phonetic)
        assertEquals("cough", formBase(found!!.markup))
    }

    @Test fun aFormGivesTheWordItIsAFormOfAndAnyOtherMeaningNone() {
        // For the pronunciation a form's own page lacks ("fabrics", whose page has none, is a plural of fabric).
        val plural = """<dl><dt>Noun</dt><dd><ol><li><span class="form-of-definition use-with-mention">plural of <span class="form-of-definition-link"><i class="Latn mention" lang="en"><a href="/wiki/fabric#English" title="fabric">fabric</a></i></span></span></li></ol></dd></dl>"""
        assertEquals("fabric", formBase(plural))
        val page = """<dl><dt>Verb</dt><dd><ol><li><span class="form-of-definition">past participle of <span class="form-of-definition-link"><a href="./be#English">be</a></span></span><ul><li><i>an <a href="./example">example</a></i></li></ul></li></ol></dd></dl>"""
        assertEquals("be", formBase(page))
        // A meaning with a link that is not a form's base: no word, so no other word's sound is shown.
        assertNull(formBase("""<dl><dt>Noun</dt><dd><ol><li>A large <a href="/wiki/stone#English">stone</a>.</li></ol></dd></dl>"""))
        assertNull(formBase("""<dl><dt>Noun</dt><dd><ol><li>Cloth.</li><li><span class="form-of-definition-link"><a href="/wiki/x">x</a></span></li></ol></dd></dl>"""))
    }

}
