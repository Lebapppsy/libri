package libri.core

import libri.core.dict.DetectedLanguage
import libri.core.dict.TRANSLATE_MAX
import libri.core.dict.languageChoices
import libri.core.dict.missingLanguages
import libri.core.dict.sourceLanguage
import libri.core.dict.translationCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val LANGUAGES = listOf("de", "en", "fr", "he", "id", "no", "pt", "ro", "tl", "zh")

/** test/translation.test.ts, but for telling a short selection's language by its paragraph, which this app does not do. */
class TranslationTest {
    @Test fun readsATagAsMlKitsCodeOldAndRegionalOnesToo() {
        assertEquals("pt", translationCode("pt-BR", LANGUAGES))
        assertEquals("he", translationCode("iw", LANGUAGES))
        assertEquals("id", translationCode("in", LANGUAGES))
        assertEquals("no", translationCode("nb_NO", LANGUAGES))
        assertEquals("tl", translationCode("fil", LANGUAGES))
        assertEquals("", translationCode("xx", LANGUAGES))
    }

    @Test fun takesTheLanguageToldWithConfidenceElseTheBooksElseTheOneGivenForTheBookElseAsks() {
        assertEquals("fr", sourceLanguage(DetectedLanguage("fr", 0.9), "", null, LANGUAGES))
        assertEquals("de", sourceLanguage(DetectedLanguage("fr", 0.3), "de-DE", null, LANGUAGES))
        assertEquals("ro", sourceLanguage(null, "", "ro", LANGUAGES))
        assertNull(sourceLanguage(DetectedLanguage("", 0.9), "", null, LANGUAGES))
    }

    @Test fun downloadsOnlyWhatIsMissingEnglishNever() {
        assertEquals(listOf("fr"), missingLanguages("fr", "en", emptyList()))
        assertEquals(listOf("ro"), missingLanguages("fr", "ro", listOf("fr")))
        assertEquals(listOf("ro"), missingLanguages("ro", "ro", emptyList()))
        assertEquals(emptyList<String>(), missingLanguages("en", "de", listOf("de")))
    }

    @Test fun offersThePhonesLanguageFirstThenTheRestByName() {
        val names = mapOf("de" to "German", "en" to "English", "fr" to "French", "ro" to "Romanian")
        val name = { code: String -> names[code] ?: code }
        assertEquals(listOf("ro", "en", "fr", "de"), languageChoices(listOf("ro", "en", "fr", "de"), "ro-RO", name))
        assertEquals(listOf("en", "fr", "de", "ro"), languageChoices(listOf("ro", "en", "fr", "de"), "ja-JP", name))
    }

    @Test fun translatesUpToAThousandCharacters() {
        assertEquals(1000, TRANSLATE_MAX)
    }
}
