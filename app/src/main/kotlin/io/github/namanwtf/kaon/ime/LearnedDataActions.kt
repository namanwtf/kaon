package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.personal.PersonalDetail
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedWordItem
import io.github.namanwtf.kaon.ui.state.PersonalItem
import io.github.namanwtf.kaon.vault.LearnedDataUnavailable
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

    /**
     * Forgets one learned word of [language] and the pairs it is in, or with [undoneTo] one undone correction, or with [fixedTo]
     * one of the user's own corrections. True if it was there. Written to the disk at once, in the background.
     */
    fun forgetWord(language: String, word: String, undoneTo: String? = null, fixedTo: String? = null): Boolean = false

    /**
     * Forgets everything that was learned (words, word pairs, counters, in every language, and the email addresses, phone
     * numbers and addresses). Cannot be undone.
     */
    fun clearAll()

    /** Forgets every one of the user's own corrections, in every language (and nothing else); how many there were. */
    fun clearCorrections(): Int = 0

    /** The learned email addresses, phone numbers and postal addresses, by kind, best first. */
    fun personalDetails(): List<PersonalDetail> = emptyList()

    /** Forgets one of them; true if it was there. Written to the disk at once, in the background. */
    fun forgetPersonal(kind: PersonalKind, value: String): Boolean = false

    /** Forgets all of them (and nothing else). */
    fun clearPersonal() {}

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

/**
 * [LearnedDataActions] on the keyboard's [UserDictionaryStore] and [PersonalDetailsStore]: what the settings change is what the
 * keyboard sees at once.
 */
class KaonLearnedDataActions(private val store: UserDictionaryStore, private val personal: PersonalDetailsStore? = null) : LearnedDataActions {
    override fun learnedWordCount(): Int = store.learnedWordCount()
    override fun learnedWords(): List<LearnedWord> = store.learnedWordList()
    // a removal asked for in the settings is written at once, in the background, not 30 seconds later
    override fun forgetWord(language: String, word: String, undoneTo: String?, fixedTo: String?): Boolean =
        store.forgetLearnedWord(language, word, undoneTo, fixedTo = fixedTo).also { if (it) store.saveInBackground() }
    override fun clearAll() {
        store.clearAll()
        personal?.clear()
    }
    override fun clearCorrections(): Int {
        // one by one through the store, so a file not read yet is merged in without them too
        var n = 0
        for (w in store.learnedWordList()) {
            val meant = w.fixedTo ?: continue
            if (store.forgetLearnedWord(w.language, w.word, fixedTo = meant)) n++
        }
        // and the fixes seen once so far, so none of them is learned at its next sighting
        store.forgetFixesSeenOnce()
        if (n > 0) store.saveInBackground()
        return n
    }
    override fun personalDetails(): List<PersonalDetail> = personal?.all().orEmpty()
    override fun forgetPersonal(kind: PersonalKind, value: String): Boolean =
        (personal?.forget(kind, value) == true).also { if (it) personal?.saveInBackground() }
    override fun clearPersonal() {
        personal?.clear()
    }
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
        runCatching { actions.learnedWords().map { LearnedWordItem(it.word, it.language, it.undoneTo, it.fixedTo) } }.getOrNull()

    override fun forget(item: LearnedWordItem): DataActionResult =
        attempt { if (actions.forgetWord(item.language, item.word, item.undoneTo, item.fixedTo)) DataActionResult.Done() else DataActionResult.Failed }

    override fun personalDetails(): List<PersonalItem>? =
        runCatching { actions.personalDetails().map { PersonalItem(it.kind, it.value) } }.getOrNull()

    override fun forgetPersonal(item: PersonalItem): DataActionResult =
        attempt { if (actions.forgetPersonal(item.kind, item.value)) DataActionResult.Done() else DataActionResult.Failed }

    override fun clearPersonal(): DataActionResult = attempt { actions.clearPersonal(); DataActionResult.Done() }

    override fun clear(): DataActionResult = attempt { actions.clearAll(); DataActionResult.Done() }

    override fun clearCorrections(): DataActionResult = attempt { actions.clearCorrections(); DataActionResult.Done() }

    override fun export(out: OutputStream): DataActionResult = attempt { actions.exportTo(out); DataActionResult.Done() }

    override fun import(input: InputStream): DataActionResult =
        attempt { DataActionResult.Done(actions.importFrom(input).let { if (it == 1) "1 word" else "$it words" }) }

    private inline fun attempt(block: () -> DataActionResult): DataActionResult =
        try {
            block()
        } catch (e: LearnedDataUnavailable) {
            DataActionResult.Unavailable
        } catch (e: Exception) {
            DataActionResult.Failed
        }
}
