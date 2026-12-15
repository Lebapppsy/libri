package libri.core.dict

/*
 * The languages ticked on the Dictionary page, the only ones offered for definitions. Until the reader ticks any,
 * English and the library's languages that have a dictionary are ticked.
 */

/** A stored list of ticked languages: the known ones, once each, in the dictionary's order; null when none is kept. */
fun parseDictLanguages(value: Any?): List<String>? {
    if (value !is List<*>) return null
    val wanted = value.filterIsInstance<String>().mapTo(HashSet()) { baseLanguage(it) }
    val known = DEFINITION_LANGUAGES.filter { it in wanted }
    return known.ifEmpty { null }
}

/** The ticked languages; a language set under One language (`dictLanguage`, not "auto") stays ticked. */
fun tickedLanguages(setting: List<String>?, libraryLanguages: List<String>, dictLanguage: String = "auto"): List<String> {
    val wanted = HashSet(setting ?: (listOf("en") + libraryLanguages.map { baseLanguage(it) }))
    if (dictLanguage != "auto") wanted.add(dictLanguage)
    return DEFINITION_LANGUAGES.filter { it in wanted }
}

/** The list after a language is ticked or unticked; the last one stays ticked. */
fun toggleLanguage(ticked: List<String>, code: String, on: Boolean): List<String> {
    val next = HashSet(ticked)
    if (on) next.add(code) else if (next.size > 1) next.remove(code)
    return DEFINITION_LANGUAGES.filter { it in next }
}

/** The sites asked for definitions in `code`: its Wiktionary, and dexonline.ro before it for Romanian. */
fun definitionSites(code: String): List<String> {
    if (code == "ro") return listOf(DEXONLINE_NAME, "ro.wiktionary.org")
    return listOf("${definitionsWiki(code, code)}.wiktionary.org")
}
