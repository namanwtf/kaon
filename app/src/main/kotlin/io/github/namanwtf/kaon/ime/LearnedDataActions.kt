package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import java.io.InputStream
import java.io.OutputStream

/**
 * What the settings screen can do with the words and word pairs the keyboard has learned. Everything here touches files, so
 * call it off the main thread.
 *
 * [NONE] does nothing (for previews and tests); [KaonLearnedDataActions] is the real one, obtained with
 * `KaonPrediction.learnedDataActions(context)`.
 */
interface LearnedDataActions {
    /** How many words the keyboard has learned that are not in its dictionaries. */
    fun learnedWordCount(): Int

    /** Every learned word with its language, sorted. Empty when there is none. */
    fun learnedWords(): List<LearnedWord> = emptyList()

    /** Forgets one learned word of [language] and the pairs it is in, or with [undoneTo] one undone correction. True if it was there. */
    fun forgetWord(language: String, word: String, undoneTo: String? = null): Boolean = false

    /** Forgets everything that was learned (words, word pairs, counters), in every language. Cannot be undone. */
    fun clearAll()

    /** Writes a backup of everything learned to [out] (not closed). The format is private to Kaon and is read by [importFrom]. */
    fun exportTo(out: OutputStream)

    /**
     * Reads a backup written by [exportTo] or a plain word list (one word per line) from [input] (not closed) and adds it to
     * what was learned. Returns the number of new words. Throws [IllegalArgumentException] if the data is damaged or too big;
     * nothing changes then.
     */
    fun importFrom(input: InputStream): Int

    companion object {
        val NONE: LearnedDataActions = object : LearnedDataActions {
            override fun learnedWordCount() = 0
            override fun clearAll() {}
            override fun exportTo(out: OutputStream) {}
            override fun importFrom(input: InputStream) = 0
        }
    }
}

/** [LearnedDataActions] on the keyboard's [UserDictionaryStore]: what the settings change is what the keyboard sees at once. */
class KaonLearnedDataActions(private val store: UserDictionaryStore) : LearnedDataActions {
    override fun learnedWordCount(): Int = store.learnedWordCount()
    override fun learnedWords(): List<LearnedWord> = store.learnedWordList()
    override fun forgetWord(language: String, word: String, undoneTo: String?): Boolean = store.forgetLearnedWord(language, word, undoneTo)
    override fun clearAll() = store.clearAll()
    override fun exportTo(out: OutputStream) = store.exportTo(out)
    override fun importFrom(input: InputStream): Int = store.importFrom(input)
}

/**
 * Adapts [LearnedDataActions] to the settings screen's own interface: results become short messages, and failures never
 * carry an exception text.
 */
class SettingsLearnedDataActions(private val actions: LearnedDataActions) : io.github.namanwtf.kaon.ui.state.LearnedDataActions {
    override val isAvailable: Boolean get() = true

    override fun learnedWordCount(): Int? = runCatching { actions.learnedWordCount() }.getOrNull()

    override fun learnedWords(): List<LearnedWordItem>? =
        runCatching { actions.learnedWords().map { LearnedWordItem(it.word, it.language, it.undoneTo) } }.getOrNull()

    override fun forget(item: LearnedWordItem): DataActionResult =
        attempt { if (actions.forgetWord(item.language, item.word, item.undoneTo)) DataActionResult.Done() else DataActionResult.Failed }

    override fun clear(): DataActionResult = attempt { actions.clearAll(); DataActionResult.Done() }

    override fun export(out: OutputStream): DataActionResult = attempt { actions.exportTo(out); DataActionResult.Done() }

    override fun import(input: InputStream): DataActionResult =
        attempt { DataActionResult.Done(actions.importFrom(input).let { if (it == 1) "1 word" else "$it words" }) }

    private inline fun attempt(block: () -> DataActionResult): DataActionResult =
        try {
            block()
        } catch (e: Exception) {
            DataActionResult.Failed
        }
}
