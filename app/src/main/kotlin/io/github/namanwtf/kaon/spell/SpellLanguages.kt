package io.github.namanwtf.kaon.spell

import io.github.namanwtf.kaon.ime.KdicDictionaries

/**
 * Which of Kaon's dictionaries check a word: from the language Android asks for (the spell checker language chosen in
 * Android's settings, or the system language) and the languages switched on in Kaon. Pure Kotlin.
 */
object SpellLanguages {
    /** How many other languages of the same alphabet count a word as known, as when typing ([KdicDictionaries.MAX_MIX]). */
    const val MAX_OTHERS = KdicDictionaries.MAX_MIX

    /**
     * The dictionary language of the locale Android hands the spell checker ("en_US" -> "en", "iw_IL" -> "he", "nb_NO" ->
     * "nb"), or null for none. Hinglish arrives as the subtype's locale "hi_ZZ", or as "hi-Latn" / "hi_IN_#Latn" (Hindi in
     * Latin letters): all give "hi-latn", Hindi in Devanagari stays "hi". Serbian in Latin letters ("sr_ZZ", "sr-Latn") gives
     * the Serbo-Croatian "sh" of Croatian and Bosnian, Serbian in Cyrillic stays "sr".
     */
    fun ofLocale(locale: String?): String? {
        val (lang, rest) = split(locale) ?: return null
        val latin = "latn" in rest || (lang in ZZ_LATIN && "zz" in rest)
        val base = KdicDictionaries.languageOf(lang)
        return if (latin && KdicDictionaries.scriptOf(base) != LATIN) KdicDictionaries.languageOf("$base-latn") else base
    }

    /**
     * The session language for [locale] with the user's [enabled] languages: [ofLocale] when that language is switched on,
     * otherwise the language 0.1.30 made of the locale ([legacyOfLocale]), so that a phone that does not use the
     * languages added after 0.1.30 is checked exactly as before.
     */
    fun sessionOf(locale: String?, enabled: List<String>): String? {
        val now = ofLocale(locale) ?: return null
        return if (now in enabled) now else legacyOfLocale(locale)
    }

    /**
     * What 0.1.30 made of [locale]: [ofLocale], except for the Serbo-Croatian "sh" added after it. 0.1.30 kept Croatian and
     * Bosnian as "hr" and "bs", Serbian as "sr" ("sr_ZZ" was not Latin then) and Serbian in Latin letters as "sr-latn".
     */
    fun legacyOfLocale(locale: String?): String? {
        val now = ofLocale(locale)
        if (now != "sh") return now
        val (lang, rest) = split(locale) ?: return null
        return if (lang == "sr") (if ("latn" in rest) "sr-latn" else "sr") else lang
    }

    /** The language subtag of [locale] in lower case and its other subtags, or null when it has no language. */
    private fun split(locale: String?): Pair<String, List<String>>? {
        val s = locale?.trim().orEmpty()
        if (s.isEmpty()) return null
        val parts = s.split('_', '-')
        val lang = parts[0].lowercase()
        if (!lang.all { it in 'a'..'z' } || lang.length !in 2..3) return null
        return lang to parts.drop(1).filter { it.isNotEmpty() }.map { it.removePrefix("#").lowercase() }
    }

    /**
     * The alphabet a word is written in, as [KdicDictionaries.scriptOf] names them ("latn", "cyrl", "grek", "hebr", "arab",
     * "deva"), from its first letter; null for any other alphabet (the word is then not checked: Kaon has no dictionary for it).
     */
    fun scriptOfWord(word: String): String? {
        for (c in word) {
            if (!c.isLetter()) continue
            return when (Character.UnicodeScript.of(c.code)) {
                Character.UnicodeScript.LATIN -> LATIN
                Character.UnicodeScript.CYRILLIC -> "cyrl"
                Character.UnicodeScript.GREEK -> "grek"
                Character.UnicodeScript.HEBREW -> "hebr"
                Character.UnicodeScript.ARABIC -> "arab"
                Character.UnicodeScript.DEVANAGARI -> "deva"
                Character.UnicodeScript.BENGALI -> "beng"
                Character.UnicodeScript.GURMUKHI -> "guru"
                Character.UnicodeScript.GUJARATI -> "gujr"
                Character.UnicodeScript.ORIYA -> "orya"
                Character.UnicodeScript.TAMIL -> "taml"
                Character.UnicodeScript.TELUGU -> "telu"
                Character.UnicodeScript.KANNADA -> "knda"
                Character.UnicodeScript.MALAYALAM -> "mlym"
                Character.UnicodeScript.GEORGIAN -> "geor"
                Character.UnicodeScript.ARMENIAN -> "armn"
                else -> null
            }
        }
        return null
    }

    /** The dictionaries that check a word: [main] is searched for suggestions, [others] only make a word known. */
    data class Plan(val main: String, val others: List<String>)

    /**
     * The dictionaries for a word in [script], in a text Android asks about in [session] (a dictionary language from
     * [ofLocale], or null when it gives none), with the user's [enabled] languages (dictionary languages that have a dictionary,
     * in the user's order). Null: the word is not checked.
     *
     *  - A word in the session language's alphabet is checked in the session language, if it is switched on in Kaon. A
     *    language that is not switched on is not checked at all: Kaon's dictionaries say nothing about a language the user does
     *    not type in, and German checked with English words would be red all over.
     *  - A word in another alphabet (a Russian word in an English text), or any word when there is no session language, is
     *    checked in the first switched-on language of its alphabet; none: not checked.
     *  - The other switched-on languages of the same alphabet (at most [MAX_OTHERS]) count a word as known, as when typing in
     *    two languages: a Hinglish word in an English text is not a typo.
     *
     * The alphabet of a session language that is not switched on is the one of 0.1.30 ([KdicDictionaries.legacyScriptOf]): a
     * phone in Marathi with Hindi switched on checks Devanagari words in Hindi, one in Bengali with English switched on leaves
     * Latin words unchecked, as before the languages after 0.1.30 were added.
     */
    fun plan(session: String?, script: String, enabled: List<String>): Plan? {
        val sessionScript = session?.let { if (it in enabled) KdicDictionaries.scriptOf(it) else KdicDictionaries.legacyScriptOf(it) }
        val main = if (session != null && sessionScript == script) {
            session.takeIf { it in enabled } ?: return null
        } else {
            enabled.firstOrNull { KdicDictionaries.scriptOf(it) == script } ?: return null
        }
        val others = enabled.filter { it != main && KdicDictionaries.scriptOf(it) == script }.take(MAX_OTHERS)
        return Plan(main, others)
    }

    /**
     * The user's switched-on languages as dictionary languages, in their order, each once, only those with a dictionary
     * ([available]): `en_qwerty, en_dvorak, hi_latn_qwerty` -> `en, hi-latn`.
     */
    fun enabledLanguages(layouts: List<String>, available: (String) -> Boolean): List<String> =
        layouts.map { KdicDictionaries.languageOf(it) }.distinct().filter(available)

    private const val LATIN = "latn"

    /** The languages whose spell checker subtype in Latin letters is "<language>_ZZ" (res/xml/spellchecker.xml). */
    private val ZZ_LATIN = setOf("hi", "sr")
}
