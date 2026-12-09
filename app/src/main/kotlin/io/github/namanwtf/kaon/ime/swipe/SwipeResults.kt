package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import java.util.Locale

/** Turns decoder output into the words offered to the user. */
object SwipeResults {
    /**
     * Surface forms of [candidates], best first, without duplicates, at most [max]. With [shifted] the first letter is
     * capitalised by the rules of [locale] (Turkish "iyi" becomes "İyi"; the word is still the same word, so duplicates are
     * removed after casing). With [allCaps] (caps lock) the whole word is in capitals.
     */
    fun format(candidates: List<SwipeCandidate>, shifted: Boolean, max: Int = 3, locale: Locale = Locale.ROOT, allCaps: Boolean = false): List<String> {
        val out = ArrayList<String>(max)
        for (c in candidates) {
            if (out.size >= max) break
            val s = c.surface
            if (s.isEmpty()) continue
            val w = if (allCaps) s.uppercase(locale) else if (shifted) CaseText.capitalizeFirst(s, locale) else s
            if (w !in out) out += w
        }
        return out
    }
}
