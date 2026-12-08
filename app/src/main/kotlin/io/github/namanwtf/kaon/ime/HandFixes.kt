package io.github.namanwtf.kaon.ime

/**
 * Notices the user fixing a word by hand, for "Learn from your corrections": which word the word being typed now replaces.
 * In memory only, for the word just finished; [InputLogic] tells it what happens and asks [take] when a word is finished.
 *
 * A word is fixed by hand when, right after it was finished, the user
 *  - backspaces into it and changes it ([reopened]);
 *  - undoes its auto-correction and types another word in its place ([undone]);
 *  - deletes it with the delete-word gesture and types another word in its place ([deleted]).
 * Picking a word from the bar instead of the typed one is told to the provider directly. Anything else (the cursor moved, the
 * field changed, a new word started) forgets it ([forget]).
 */
internal class HandFixes {
    /** The word finished last, as it was written into the text. */
    private var lastWord: String? = null

    /** The word the composing word replaces, if the user is fixing one. */
    private var from: String? = null

    /** True if [from] was committed (and counted as typed) before the fix began; false for an undone correction's word. */
    private var fromCommitted = false

    /** What [take] gave last: whether that word had been committed. */
    var takenCommitted = false
        private set

    /** A word was finished as [word]: it is the one a fix may replace next. */
    fun finished(word: String) {
        lastWord = word
        from = null
    }

    /** Backspace made [word] the composing word again. */
    fun reopened(word: String) {
        from = word.takeIf { it == lastWord }
        fromCommitted = true
        lastWord = null
    }

    /** The auto-correction of [typed] was undone: [typed] is the composing word again. */
    fun undone(typed: String) {
        from = typed
        fromCommitted = false // the text held the correction, not the typed word
        lastWord = null
    }

    /** The delete-word gesture removed [text]; [composing] is the word that was being typed then (empty if none). */
    fun deleted(text: String, composing: String) {
        val w = text.trim()
        from = if (w.isNotEmpty() && (w == composing || composing.isEmpty() && w == lastWord)) w else null
        fromCommitted = composing.isEmpty() // a finished word was deleted; a word still being typed was never committed
        lastWord = null
    }

    fun forget() {
        lastWord = null
        from = null
    }

    /** The word the word now finished replaces (once), or null when it replaces none; [takenCommitted] says how it was. */
    fun take(): String? = from.also {
        takenCommitted = it != null && fromCommitted
        from = null
    }
}
