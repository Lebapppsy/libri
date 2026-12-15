package libri.core

import libri.core.dict.cleanSelection
import libri.core.dict.lookupCandidates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/* test/morph.test.ts. */

private const val SOFT_HYPHEN = "­"
private const val ZERO_WIDTH_SPACE = "​"
private const val NBSP = " "

/** Asserts `earlier` comes before `later` in the candidates of `word`. */
private fun expectBefore(word: String, earlier: String, later: String) {
    val candidates = lookupCandidates(word)
    assertTrue("$earlier in $candidates", earlier in candidates)
    val at = candidates.indexOf(later)
    if (at >= 0) assertTrue("$earlier before $later in $candidates", candidates.indexOf(earlier) < at)
}

class CleanSelectionTest {
    @Test fun cleansEachSelection() {
        val cases = listOf(
            "  word  " to "word",
            "word," to "word",
            "\"word.\"" to "word",
            "“word”" to "word",
            "‘word’" to "word",
            "«mot»" to "mot",
            "—word—" to "word",
            "(word)" to "word",
            "[word]!?" to "word",
            "...word..." to "word",
            "${NBSP}word$NBSP" to "word",
            "exam${SOFT_HYPHEN}ple" to "example",
            "zero${ZERO_WIDTH_SPACE}width" to "zerowidth",
            "New\n  York" to "New York",
            "dogs'" to "dogs",
            "don't" to "don't",
            "well-known" to "well-known",
        )
        for ((raw, clean) in cases) assertEquals(raw, clean, cleanSelection(raw))
    }

    @Test fun normalizesToNfc() {
        assertEquals("café", cleanSelection("café"))
    }

    /**
     * Not in the old tests: Romanian words, whose letters come in two forms (ș ț with a comma below, U+0219 and U+021B,
     * and the older ş ţ with a cedilla, U+015F and U+0163), and whose hyphens join words ("într-o", "dă-mi").
     */
    @Test fun keepsRomanianWordsWholeInBothFormsOfTheirLetters() {
        assertEquals("într-o", cleanSelection("„într-o”"))
        assertEquals("dă-mi", cleanSelection("dă-mi,"))
        assertEquals("Ștefan", cleanSelection("(Ștefan)"))
        assertEquals("Şţ", cleanSelection("«Şţ»"))
        assertEquals("țară", cleanSelection("țară!"))
        // The whole first; its parts after (Dexonline decides which it has).
        assertEquals(listOf("Într-o", "într-o", "într o", "întro", "într"), lookupCandidates("Într-o"))
        assertEquals(listOf("Dă-mi", "dă-mi", "dă mi", "dămi", "dă", "mi"), lookupCandidates("Dă-mi"))
        assertEquals(listOf("ȘI", "și"), lookupCandidates("ȘI"))
        assertEquals(listOf("Şi", "şi"), lookupCandidates("Şi"))
        assertEquals(listOf("înțelegând"), lookupCandidates("înțelegând..."))
        assertEquals(listOf("ţară"), lookupCandidates("ţară"))
        // A comma below or cedilla written as a mark after the letter is joined to it.
        assertEquals("și", cleanSelection("și"))
        assertEquals("şi", cleanSelection("şi"))
    }
}

class LookupCandidatesTest {
    @Test fun keepsTheWordThenItsLowercaseFormFirst() {
        assertEquals(listOf("Running", "running", "run"), lookupCandidates("Running,").take(3))
    }

    @Test fun returnsNothingForEmptyOrPunctuationOnlySelections() {
        assertEquals(emptyList<String>(), lookupCandidates(""))
        assertEquals(emptyList<String>(), lookupCandidates("   "))
        assertEquals(emptyList<String>(), lookupCandidates("— ... —"))
    }

    @Test fun triesAHyphenedWordsPartsAfterTheWhole() { // a word the dictionary has no entry for whole ("split-wedge" tracks)
        assertEquals(listOf("split-wedge", "split wedge", "splitwedge", "split", "wedge"), lookupCandidates("split-wedge"))
        assertEquals(listOf("jungle-up", "jungle up", "jungleup", "jungle", "up"), lookupCandidates("jungle-up"))
        assertEquals(listOf("Split-Wedge", "split-wedge", "split wedge", "splitwedge", "split", "wedge"), lookupCandidates("Split-Wedge"))
        // Each part with its own forms, after the whole's.
        assertEquals(listOf("spread-pads", "spread-pad", "spread pads", "spreadpads", "spread", "pads", "pad"), lookupCandidates("spread-pads"))
    }

    @Test fun returnsAPhraseWholeAndAlone() {
        assertEquals(listOf("In the meantime"), lookupCandidates("“In  the meantime,”"))
        assertEquals(listOf("ice cream"), lookupCandidates("ice cream"))
    }

    @Test fun doesNotRepeatCandidates() {
        assertEquals(listOf("word"), lookupCandidates("word"))
        for (word in listOf("Running", "boxes", "Children’s", "happily", "stopped")) {
            val candidates = lookupCandidates(word)
            assertEquals(word, candidates.size, candidates.toSet().size)
        }
    }

    @Test fun neverDerivesCandidatesShorterThanTwoLetters() {
        assertEquals(listOf("as"), lookupCandidates("as"))
        assertEquals(listOf("is"), lookupCandidates("is"))
        for (word in listOf("Ties", "used", "dying", "aping", "bed", "red")) {
            for (c in lookupCandidates(word)) assertTrue("$word: $c", c.length >= 2)
        }
        // The selection itself may be a single letter.
        assertEquals(listOf("I", "i"), lookupCandidates("I"))
    }

    @Test fun straightensCurlyApostrophesAndStripsPossessives() {
        assertEquals(listOf("don’t", "don't"), lookupCandidates("don’t"))
        assertEquals(listOf("dog's", "dog"), lookupCandidates("dog's"))
        assertEquals(listOf("Dog’s", "Dog's", "dog’s", "dog's", "dog"), lookupCandidates("Dog’s").take(5))
        assertTrue("children" in lookupCandidates("children's"))
        assertTrue("boss" in lookupCandidates("boss's"))
    }

    @Test fun findsTheBaseOfEachInflection() {
        val cases = listOf(
            // plurals and third person
            "dogs" to "dog", "horses" to "horse", "boxes" to "box", "watches" to "watch", "quizzes" to "quiz",
            "flies" to "fly", "studies" to "study", "ties" to "tie", "wolves" to "wolf", "knives" to "knife",
            // past tense
            "walked" to "walk", "liked" to "like", "agreed" to "agree", "stopped" to "stop", "cried" to "cry",
            "tied" to "tie", "added" to "add", "travelled" to "travel",
            // -ing
            "walking" to "walk", "making" to "make", "running" to "run", "hoping" to "hope", "hopping" to "hop",
            "dancing" to "dance", "arguing" to "argue", "changing" to "change", "judging" to "judge", "seeing" to "see",
            "telling" to "tell", "dying" to "die", "playing" to "play",
            // comparatives and superlatives
            "bigger" to "big", "biggest" to "big", "nicer" to "nice", "largest" to "large", "happier" to "happy",
            "happiest" to "happy", "taller" to "tall", "colder" to "cold",
            // adverbs
            "quickly" to "quick", "happily" to "happy", "simply" to "simple", "gently" to "gentle", "truly" to "true",
            "fully" to "full",
        )
        for ((word, base) in cases) {
            assertTrue("$word -> $base", base in lookupCandidates(word))
            assertTrue("${word.uppercase()} -> $base", base in lookupCandidates(word.uppercase()))
        }
    }

    @Test fun ordersTheLikelierBaseFirst() {
        expectBefore("making", "make", "mak")
        expectBefore("hoping", "hope", "hop")
        expectBefore("writing", "write", "writ")
        expectBefore("used", "use", "us")
        expectBefore("walking", "walk", "walke")
        expectBefore("wanted", "want", "wante")
        expectBefore("hopping", "hop", "hopp")
        expectBefore("running", "run", "runn")
        expectBefore("telling", "tell", "tel")
        expectBefore("added", "add", "ad")
        expectBefore("dying", "die", "dye")
        expectBefore("ties", "tie", "ty")
        expectBefore("tied", "tie", "ty")
        expectBefore("horses", "horse", "hors")
    }

    @Test fun appliesEnglishRulesOnlyToEnglishLookingWords() {
        assertEquals(listOf("Häuser", "häuser"), lookupCandidates("Häuser"))
        assertEquals(listOf("дома"), lookupCandidates("дома"))
        assertEquals(listOf("Дом", "дом"), lookupCandidates("Дом"))
    }

    @Test fun cleansBeforeDeriving() {
        assertEquals(listOf("walking", "walk"), lookupCandidates("“walk${SOFT_HYPHEN}ing,”").take(2))
    }
}
