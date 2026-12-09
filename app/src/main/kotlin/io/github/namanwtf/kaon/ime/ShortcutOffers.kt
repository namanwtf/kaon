package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.shortcuts.OwnWords
import io.github.namanwtf.kaon.shortcuts.TextShortcut
import java.util.Locale

/**
 * The user's text shortcuts on the bar ([io.github.namanwtf.kaon.shortcuts.OwnWordsStore]). [InputLogic] asks it about the word
 * being typed; everything else is here.
 *
 *  - Typing a shortcut exactly ("omw", any case) offers its expansion ("On my way!") in the bar's middle slot, the one the
 *    auto-correction usually takes. Tapping it puts the expansion in place of the shortcut, with a space after it.
 *  - With [expandOnSpace] the expansion is drawn as the auto-correction is and a space puts it in by itself; backspace right
 *    after (or the Undo chip) brings the shortcut back, and it is then left alone until the word changes.
 *  - The order, when one typed word is several things at once: the user's own shortcut first (it is what they asked for), then
 *    their learned corrections ("Learn from your corrections"), then the chat shorthand list ("Leave chat shorthand as you type
 *    it"), then the dictionary's auto-correction. A shortcut is never auto-corrected into another word, so the other two only
 *    keep the remaining slots.
 *  - Where: only where the keyboard composes words (ordinary text fields), so never in a password, email, web address, number or
 *    no-suggestion field; not in a word glued to a token ("#omw", "x.omw"), in code, or in the middle of a longer word. Also in
 *    incognito fields and with Never learn on: a shortcut is the user's own explicit data, and using one learns nothing (the
 *    shortcut and its expansion are never shown to the learning, never counted in the typing stats, and nothing is stored).
 *  - Not while the phone is locked ([locked]). In a single-line field an expansion's line breaks become spaces ([forField]).
 *  - Off ([enabled] false): nothing is offered or expanded, exactly as before shortcuts existed.
 */
class ShortcutOffers(private val source: () -> OwnWords) {
    /** "Text shortcuts" (`KaonPrefs.Keys.TEXT_SHORTCUTS`). */
    var enabled: Boolean = true

    /** "Expand shortcuts on space" (`KaonPrefs.Keys.SHORTCUTS_ON_SPACE`). */
    var expandOnSpace: Boolean = false

    /**
     * The phone is locked (the keyguard is up): nothing is offered or expanded, as with the learned personal details, so a
     * shortcut's text never shows over the lock screen. Asked only when a typed word is a shortcut.
     */
    var locked: () -> Boolean = { false }

    /** The shortcut [typed] stands for in [language] (a dictionary language, "en"), or null. Memory only: fine on every key. */
    fun find(language: String, typed: String): TextShortcut? {
        if (!enabled) return null
        val s = source().shortcutFor(language, typed) ?: return null
        return if (locked()) null else s
    }

    /**
     * The bar for [typed] when it is the shortcut [s]: the word as typed, the expansion, then what [result] (the engine's) had
     * left, none of it an auto-correction except the expansion when [expandOnSpace] is on. At most [max] entries. In a
     * single-line field ([multiLine] false) the expansion is shown as it will go in, on one line ([forField]).
     */
    fun onBar(typed: String, s: TextShortcut, result: List<Candidate>, max: Int, multiLine: Boolean = true): List<Candidate> {
        val text = forField(textFor(typed, s), multiLine)
        val out = ArrayList<Candidate>(max)
        out += Candidate(typed, CandidateKind.TYPED)
        if (max >= 2) out += Candidate(text, CandidateKind.SHORTCUT, autoCorrect = expandOnSpace)
        for (c in result) {
            if (out.size >= max) break
            if (c.kind == CandidateKind.TYPED || c.text == typed || c.text == text) continue
            out += if (c.autoCorrect) c.copy(autoCorrect = false) else c
        }
        return out
    }

    companion object {
        /** [text] as it goes into a field: whole in a multi-line field, its line breaks made spaces in a single-line one. */
        fun forField(text: String, multiLine: Boolean): String =
            if (multiLine || text.indexOf('\n') < 0) text else text.replace(LINE_BREAKS, " ").trim()

        private val LINE_BREAKS = Regex("[ \t]*\n[ \t\n]*")

        /**
         * The expansion as it goes into the text after [typed]: as the user wrote it, except that a shortcut typed with a capital
         * first letter ("Omw", at the start of a sentence) gives the expansion a capital first letter too. A shortcut typed all in
         * capitals changes nothing more (an expansion is not shouted).
         */
        fun textFor(typed: String, s: TextShortcut): String {
            val e = s.expansion
            val first = typed.firstOrNull() ?: return e
            if (!first.isUpperCase() || e.isEmpty() || !e[0].isLowerCase()) return e
            val locale = if (s.language.isEmpty()) Locale.ROOT else Locale.forLanguageTag(s.language)
            return e.substring(0, 1).uppercase(locale) + e.substring(1)
        }
    }
}
