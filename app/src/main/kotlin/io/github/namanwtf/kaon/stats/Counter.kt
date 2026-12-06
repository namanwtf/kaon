package io.github.namanwtf.kaon.stats

/**
 * Everything the typing stats keep: one whole number per entry, nothing else. No text, no word, no app, no field type and no
 * time of any key press is ever stored (see `docs/STATS.md`). Adding a statistic means adding one entry here, one
 * `TypingStats.record(Counter.X)` call where it happens, and one card on the screen.
 *
 * @property key the name the number is stored under (never changes once released)
 * @property optional the screen shows its card only once the number is above zero (a feature that not everyone uses)
 */
enum class Counter(val key: String, val optional: Boolean = false) {
    /** Words finished by tapping their letters (a word that was auto-corrected counts here too: its letters were tapped). */
    WORDS_TAPPED("words_tapped"),

    /** Words typed with one glide over the letters. */
    WORDS_SWIPED("words_swiped"),

    /** Words chosen from the suggestion strip. */
    WORDS_PICKED("words_picked"),

    /** Words inserted by flicking up on a key. */
    WORDS_FLICKED("words_flicked"),

    /** Key taps the shortcuts above saved, an estimate (see [TypingStats.tapsSaved]). */
    TAPS_SAVED("taps_saved"),

    /** Words Kaon corrected for you when you ended them. */
    AUTOCORRECTED("autocorrected"),

    /** Corrections you took back with the backspace key right after they were made. */
    AUTOCORRECT_UNDONE("autocorrect_undone"),

    /** Emoji picked from the suggestion strip. Wired by the emoji feature; the card appears once there is one. */
    EMOJI_PICKED("emoji_picked", optional = true),
}
