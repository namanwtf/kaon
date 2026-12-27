package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds

/**
 * The layouts added after 0.1.30 (docs/MULTILANGUAGE.md, "The other Indian languages" and "More languages"). Each is a new
 * language the user adds in Settings, Languages: until then nothing of it may reach the keyboard, so that whoever does not add
 * one types exactly as in 0.1.30. Pure.
 */
object AddedLayouts {
    val AFTER_0_1_30: Set<String> = setOf(
        "bn_inscript", "mr_inscript", "ta_inscript", "te_inscript", "gu_inscript", "kn_inscript", "ml_inscript", "pa_inscript",
        "ur_standard",
        "bn_translit_qwerty", "mr_translit_qwerty", "ta_translit_qwerty", "te_translit_qwerty", "gu_translit_qwerty",
        "kn_translit_qwerty", "ml_translit_qwerty", "pa_translit_qwerty",
        "vi_qwerty", "hr_qwertz", "bs_qwertz", "sr_latn_qwertz", "sr_cyrillic", "az_qwerty", "uz_qwerty", "sw_qwerty",
        "eu_qwerty", "gl_qwerty", "cy_qwerty", "ka_qwerty", "hy_phonetic",
        // Korean, Japanese and Chinese (docs/CJK.md)
        "ko_dubeolsik", "ja_romaji", "ja_12key", "zh_pinyin", "zh_hant_pinyin",
    )

    /**
     * The layouts of [AFTER_0_1_30] whose shift key writes a second letter, not a capital (InScript, Georgian): the automatic
     * capital at the start of a sentence would type that other letter, so they get none (Korean too). Hindi's InScript keeps the behaviour
     * of 0.1.30.
     */
    val NO_AUTO_SHIFT: Set<String> = setOf(
        "bn_inscript", "mr_inscript", "ta_inscript", "te_inscript", "gu_inscript", "kn_inscript", "ml_inscript", "pa_inscript",
        "ka_qwerty",
        // Korean has no capitals: a shifted key is a doubled consonant or another vowel
        "ko_dubeolsik", "ja_romaji", "ja_12key", "zh_pinyin", "zh_hant_pinyin",
    )

    /** The automatic shift for a sentence start on the language layout [languageId]: none on [NO_AUTO_SHIFT] (a custom layout as its base). */
    fun autoShift(languageId: String, advice: AutoShift): AutoShift =
        if (CustomLayoutIds.baseOf(languageId) in NO_AUTO_SHIFT) AutoShift.NONE else advice

    /** True if [languageId] is, or is a custom layout made from, one of [AFTER_0_1_30]. */
    fun isAdded(languageId: String): Boolean = CustomLayoutIds.baseOf(languageId) in AFTER_0_1_30

    /**
     * Whether the keyboard follows the system to the layout [id] of a subtype it switched to. The system may pick one of the
     * subtypes declared for the new languages on its own (a phone in Bengali now matches `bn_IN`): a layout of [AFTER_0_1_30]
     * is used only if the user switched it on ([enabled]). Every other layout behaves as in 0.1.30.
     */
    fun followsSubtype(id: String, enabled: List<String>): Boolean = id !in AFTER_0_1_30 || id in enabled
}
