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
 *  * [CHINESE], `zh_pinyin`: Latin keys typed as pinyin, written as Simplified Chinese from the candidates on the strip.
 *
 * A layout of the user's own made from one of them ([CustomLayoutIds]) types as its base.
 */
object Cjk {
    const val KOREAN = "ko_dubeolsik"
    const val JAPANESE = "ja_romaji"
    const val CHINESE = "zh_pinyin"

    /** Every CJK layout. */
    val LAYOUTS: Set<String> = setOf(KOREAN, JAPANESE, CHINESE)

    /** True for [KOREAN] (or a layout of the user's own made from it). */
    fun isKorean(layoutId: String?): Boolean = layoutId != null && base(layoutId) == KOREAN

    /** True for the layouts whose words are converted from what is typed: [JAPANESE] and [CHINESE]. */
    fun converts(layoutId: String?): Boolean = layoutId != null && base(layoutId).let { it == JAPANESE || it == CHINESE }

    /** True for any CJK layout. */
    fun isLayout(layoutId: String?): Boolean = layoutId != null && base(layoutId) in LAYOUTS

    /** The language of a converting layout ("ja", "zh"), or null. */
    fun conversionLanguage(layoutId: String?): String? = when (layoutId?.let(::base)) {
        JAPANESE -> "ja"
        CHINESE -> "zh"
        else -> null
    }

    private fun base(id: String): String = CustomLayoutIds.baseOf(id)
}
