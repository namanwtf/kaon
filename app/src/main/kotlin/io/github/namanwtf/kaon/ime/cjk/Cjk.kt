package io.github.namanwtf.kaon.ime.cjk

import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds

/**
 * The Korean, Japanese and Chinese layouts (docs/CJK.md). Each is a language the user adds in Settings, Languages, like the
 * other languages added after 0.1.30 ([io.github.namanwtf.kaon.ime.AddedLayouts]): until then nothing here is ever reached,
 * and every other layout types exactly as before (each check below is one comparison of the layout id).
 *
 *  * [KOREAN], `ko_dubeolsik`: the 2-set Hangul keys; the keys compose syllables as they are typed ([Hangul]), and the
 *    Korean words of its pack are suggested on the strip.
 *  * [JAPANESE], `ja_romaji`: Latin keys typed as kana ([Romaji]), converted to kanji from the candidates on the strip.
 *  * [JAPANESE_12KEY], `ja_12key`: the kana typed by flicking twelve keys ([io.github.namanwtf.kaon.keyboard.KeyboardLayout.flick]),
 *    with a key for the marks ([Romaji.marked]), converted the same way.
 *  * [CHINESE], `zh_pinyin`: Latin keys typed as pinyin, written as Simplified Chinese from the candidates on the strip.
 *  * [CHINESE_TRADITIONAL], `zh_hant_pinyin`: the same keys and dictionary, written in Traditional characters (OpenCC's table
 *    in its pack, [Variant]).
 *
 * A layout of the user's own made from one of them ([CustomLayoutIds]) types as its base.
 */
object Cjk {
    const val KOREAN = "ko_dubeolsik"
    const val JAPANESE = "ja_romaji"
    const val JAPANESE_12KEY = "ja_12key"
    const val CHINESE = "zh_pinyin"
    const val CHINESE_TRADITIONAL = "zh_hant_pinyin"

    /** Every CJK layout. */
    val LAYOUTS: Set<String> = setOf(KOREAN, JAPANESE, JAPANESE_12KEY, CHINESE, CHINESE_TRADITIONAL)

    /** True for [KOREAN] (or a layout of the user's own made from it). */
    fun isKorean(layoutId: String?): Boolean = layoutId != null && base(layoutId) == KOREAN

    /** True for the layouts whose words are converted from what is typed: [JAPANESE] and [CHINESE]. */
    fun converts(layoutId: String?): Boolean = conversionLanguage(layoutId) != null

    /** True for the layout that writes Traditional characters ([CHINESE_TRADITIONAL]). */
    fun traditional(layoutId: String?): Boolean = layoutId != null && base(layoutId) == CHINESE_TRADITIONAL

    /** True for the 12-key kana layout ([JAPANESE_12KEY]), whose marks key changes the last kana. */
    fun isKanaKeys(layoutId: String?): Boolean = layoutId != null && base(layoutId) == JAPANESE_12KEY

    /** True for any CJK layout. */
    fun isLayout(layoutId: String?): Boolean = layoutId != null && base(layoutId) in LAYOUTS

    /** The language of a converting layout ("ja", "zh"), or null. */
    fun conversionLanguage(layoutId: String?): String? = when (layoutId?.let(::base)) {
        JAPANESE, JAPANESE_12KEY -> "ja"
        CHINESE, CHINESE_TRADITIONAL -> "zh"
        else -> null
    }

    /**
     * Where a converting layout keeps the conversions the user picked, in the learned words ([UserDictionaryStore], encrypted like
     * every learned word): "ja", "zh", and "zh-hant" for Traditional (its words are written otherwise). Null for other layouts.
     */
    fun learnedLanguage(layoutId: String?): String? = when (layoutId?.let(::base)) {
        JAPANESE, JAPANESE_12KEY -> "ja"
        CHINESE -> "zh"
        CHINESE_TRADITIONAL -> "zh-hant"
        else -> null
    }

    /** The learned-word languages of the converting layouts ([learnedLanguage]). */
    val LEARNED_LANGUAGES: Set<String> = setOf("ja", "zh", "zh-hant")

    /** Joins a reading and the word picked for it in a learned word: "かんじ·漢字" (a middle dot is part of a learned word). */
    const val JOIN = '\u00b7'

    /**
     * The learned word for [text] picked for [reading] ("かんじ·漢字", "zg·中国"), or null when it cannot be one: a learned word
     * is letters only (with apostrophes, as in xi'an), of at most [MAX_LEARNED] characters.
     */
    fun learnedKey(reading: String, text: String): String? {
        if (reading.isEmpty() || text.isEmpty() || reading.length + text.length + 1 > MAX_LEARNED) return null
        if (!reading.all { it.isLetter() || it == '\'' } || !text.all { it.isLetter() } || !reading[0].isLetter()) return null
        return "$reading$JOIN$text"
    }

    /** The reading and the word of a learned conversion ([learnedKey]), or null for a word that is none. */
    fun learnedParts(key: String): Pair<String, String>? {
        val i = key.indexOf(JOIN)
        if (i <= 0 || i == key.length - 1 || key.indexOf(JOIN, i + 1) >= 0) return null
        return key.substring(0, i) to key.substring(i + 1)
    }

    /** How Settings, Learned words shows a learned conversion: "漢字 (かんじ)" (anything else as it is). */
    fun learnedShown(key: String): String = learnedParts(key)?.let { (reading, text) -> "$text ($reading)" } ?: key

    /** The learned word [learnedShown] shows ("漢字 (かんじ)" -> "かんじ·漢字"). */
    fun learnedStored(shown: String): String {
        if (!shown.endsWith(")")) return shown
        val i = shown.lastIndexOf(" (")
        if (i <= 0) return shown
        return learnedKey(shown.substring(i + 2, shown.length - 1), shown.substring(0, i)) ?: shown
    }

    /**
     * Whether [s] is what the Chinese layouts convert: Pinyin letters (a to z, ü as v), with an apostrophe between two syllables
     * where the user split them (xi'an), never at the start nor twice in a row.
     */
    fun isPinyinReading(s: CharSequence): Boolean {
        if (s.isEmpty() || s[0] !in 'a'..'z') return false
        for (k in 1 until s.length) {
            val c = s[k]
            if (c == '\'') {
                if (s[k - 1] == '\'') return false
            } else if (c !in 'a'..'z') {
                return false
            }
        }
        return true
    }

    /** The longest learned conversion, reading and word together (the learned words' own limit). */
    const val MAX_LEARNED = 32

    private fun base(id: String): String = CustomLayoutIds.baseOf(id)
}
