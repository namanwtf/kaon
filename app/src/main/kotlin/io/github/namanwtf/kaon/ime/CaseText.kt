package io.github.namanwtf.kaon.ime

import java.util.Locale

/**
 * Upper and lower casing by the rules of the language being typed, not of the device: in Turkish (and Azeri) "i" capitalises
 * to "İ" and "I" lowers to "ı", in Lithuanian the dot rules differ, and every other language is unchanged. Pure.
 */
object CaseText {
    /** The casing locale of a layout id ("tr_q") or a language tag ("tr-TR"); [Locale.ROOT] for an empty or unknown one. */
    fun localeOf(idOrTag: String): Locale {
        val lang = idOrTag.substringBefore('_').substringBefore('-')
        return if (lang.isEmpty()) Locale.ROOT else Locale.forLanguageTag(lang)
    }

    /**
     * [s] with its first letter in capitals (a ligature-like letter such as "ǆ" in title case, "ß" stays "Ss"). Georgian
     * (Mkhedruli) is unchanged: it has no capitals, and the Mtavruli letters Unicode maps it to are for all-caps text only.
     */
    fun capitalizeFirst(s: String, locale: Locale): String {
        if (s.isEmpty() || isMkhedruli(s.codePointAt(0))) return s
        val n = Character.charCount(s.codePointAt(0))
        val head = s.substring(0, n)
        val up = head.uppercase(locale)
        val cased = if (up.codePointCount(0, up.length) == 1) up else head.replaceFirstChar { it.titlecase() }
        return cased + s.substring(n)
    }

    /** A letter of the Georgian alphabet (ა-ჿ), whose title case is itself. */
    fun isMkhedruli(cp: Int): Boolean = cp in 0x10D0..0x10FA || cp in 0x10FD..0x10FF

    fun upper(s: String, locale: Locale): String = s.uppercase(locale)

    fun lower(s: String, locale: Locale): String = s.lowercase(locale)
}
