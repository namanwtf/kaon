package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.personal.PersonalDetail
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.shortcuts.OwnWords
import io.github.namanwtf.kaon.shortcuts.OwnWordsStore
import io.github.namanwtf.kaon.shortcuts.OwnWordsUnreadable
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
     * [exportTo], saying whether the user's own words and shortcuts had to be left out (their file can never be read). The
     * default (no own words here) is [exportTo] alone.
     */
    fun exportCounted(out: OutputStream): ExportResult {
        exportTo(out)
        return ExportResult()
    }

    /**
     * Reads a backup written by [exportTo] or a plain word list (one word per line) from [input] (not closed) and adds it to
     * what was learned. Returns the number of new words. Throws [IllegalArgumentException] if the data is damaged or too big;
     * nothing changes then.
     */
    fun importFrom(input: InputStream): Int

    /**
     * [importFrom], and the user's own words and shortcuts the backup brings: how many learned words, own words and shortcuts
     * were added. The default (no own words here) is [importFrom] alone.
     */
    fun importCounted(input: InputStream): ImportCount = ImportCount(importFrom(input))

    /**
     * The user's own words and shortcuts; [OwnWords.EMPTY] where there are none. Throws [LearnedDataUnavailable] while they cannot
     * be read, and [OwnWordsUnreadable] when their file can never be read.
     */
    fun ownWords(): OwnWords = OwnWords.EMPTY

    /** Their file is there but can never be read: only deleting it helps. */
    fun ownWordsUnreadable(): Boolean = false

    /** Changes the user's own words and shortcuts with [change] and writes them at once; returns what is kept now. */
    fun changeOwnWords(change: (OwnWords) -> OwnWords): OwnWords = OwnWords.EMPTY

    /** Deletes every one of the user's own words and shortcuts. */
    fun clearOwnWords() {}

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
 * What an import added: learned words, the user's own words, and their shortcuts. [ownUnreadable]: the backup had own words, but
 * the file of the ones on this phone can never be read, so they were not merged (the learned words were).
 */
data class ImportCount(val words: Int, val ownWords: Int = 0, val shortcuts: Int = 0, val ownUnreadable: Boolean = false)

/** What an export left out: [ownLeftOut], the user's own words and shortcuts, whose file can never be read. */
data class ExportResult(val ownLeftOut: Boolean = false)

/**
 * [LearnedDataActions] on the keyboard's [UserDictionaryStore], [PersonalDetailsStore] and [OwnWordsStore]: what the settings
 * change is what the keyboard sees at once.
 *
 * A backup is the learned words' own format ([UserDictionaryStore.exportTo]), followed, when the user has words or shortcuts of
 * their own, by those ([OwnWords.serialize]), their length (4 bytes) and [OWN_MAGIC] at the very end. Kaon 0.1.13 reads such a
 * backup as it always did (it stops after the learned words and never looks at the rest); a backup of 0.1.13 has no end mark
 * and brings no own words.
 */
class KaonLearnedDataActions(
    private val store: UserDictionaryStore,
    private val personal: PersonalDetailsStore? = null,
    private val own: OwnWordsStore? = null,
) : LearnedDataActions {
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
    override fun exportTo(out: OutputStream) {
        exportCounted(out)
    }

    override fun exportCounted(out: OutputStream): ExportResult {
        // read first: a backup that cannot hold them must not look whole (a file that can never be read again has nothing to
        // give: the rest is exported, and the result says they were left out)
        var leftOut = false
        val mine = try {
            own?.read()
        } catch (_: OwnWordsUnreadable) {
            leftOut = true
            null
        }?.takeIf { !it.isEmpty }?.serialize()
        store.exportTo(out)
        if (mine != null) {
            out.write(mine)
            out.write(java.nio.ByteBuffer.allocate(4).putInt(mine.size).array())
            out.write(OWN_MAGIC)
            out.flush()
        }
        return ExportResult(ownLeftOut = leftOut)
    }

    override fun importFrom(input: InputStream): Int = importCounted(input).let { it.words + it.ownWords }

    override fun importCounted(input: InputStream): ImportCount {
        val bytes = readLimited(input)
        val split = splitOwn(bytes)
        // the own words are parsed before anything is changed: a damaged backup changes nothing
        val mine = split?.second?.let { OwnWords.parse(it) }
        // and the own words must be readable now, before the learned words change (throws LearnedDataUnavailable if not). A file
        // of them that can never be read is left alone: the learned words, kept apart from it, are imported all the same
        var unreadable = false
        if (mine != null) {
            try {
                own?.read()
            } catch (_: OwnWordsUnreadable) {
                unreadable = true
            }
        }
        val words = store.importFrom(java.io.ByteArrayInputStream(split?.first ?: bytes))
        if (mine == null || own == null || unreadable) return ImportCount(words, ownUnreadable = unreadable)
        var added = Triple(OwnWords.EMPTY, 0, 0)
        own.update { have -> have.merge(mine).also { added = it }.first }
        return ImportCount(words, ownWords = added.third, shortcuts = added.second)
    }

    override fun ownWords(): OwnWords = own?.read() ?: OwnWords.EMPTY

    override fun ownWordsUnreadable(): Boolean = own?.isUnreadable == true

    override fun changeOwnWords(change: (OwnWords) -> OwnWords): OwnWords = own?.update(change) ?: OwnWords.EMPTY

    override fun clearOwnWords() {
        own?.clear()
    }

    private fun readLimited(input: InputStream): ByteArray {
        val limit = UserDictionaryStore.MAX_IMPORT_BYTES + OwnWords.MAX_FILE_BYTES + OWN_TRAILER
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= limit) { "backup too large" }
        }
        return out.toByteArray()
    }

    companion object {
        /** The end of a backup that holds the user's own words and shortcuts (see the class comment). */
        val OWN_MAGIC: ByteArray = "KAONOWN1".toByteArray(Charsets.US_ASCII)
        private const val OWN_TRAILER = 12

        /** The learned-words part and the own-words part of [bytes], or null when it has no own-words end mark. */
        internal fun splitOwn(bytes: ByteArray): Pair<ByteArray, ByteArray>? {
            val n = bytes.size
            if (n < OWN_TRAILER) return null
            for (i in OWN_MAGIC.indices) if (bytes[n - OWN_MAGIC.size + i] != OWN_MAGIC[i]) return null
            val len = java.nio.ByteBuffer.wrap(bytes, n - OWN_TRAILER, 4).int
            require(len in 1..(n - OWN_TRAILER)) { "damaged backup" }
            val start = n - OWN_TRAILER - len
            return bytes.copyOfRange(0, start) to bytes.copyOfRange(start, n - OWN_TRAILER)
        }
    }
}

/**
 * Adapts [LearnedDataActions] to the settings screen's own interface: results become short messages, and failures never
 * carry an exception text.
 */
class SettingsLearnedDataActions(private val actions: LearnedDataActions) : io.github.namanwtf.kaon.ui.state.LearnedDataActions {
    override val isAvailable: Boolean get() = true

    override fun learnedWordCount(): Int? = runCatching { actions.learnedWordCount() }.getOrNull()

    // Korean words are kept as the keys they are typed with (ㄱㅏㅂㅅ, docs/CJK.md): shown as the syllables (값), and back to the keys
    // to forget one; a conversion picked in Japanese or Chinese (かんじ·漢字) is shown as the word and its reading, 漢字 (かんじ)
    override fun learnedWords(): List<LearnedWordItem>? =
        runCatching {
            actions.learnedWords().map {
                val f = shown(it.language)
                LearnedWordItem(f(it.word), it.language, it.undoneTo?.let(f), it.fixedTo?.let(f))
            }
        }.getOrNull()

    override fun forget(item: LearnedWordItem): DataActionResult =
        attempt {
            val f = stored(item.language)
            if (actions.forgetWord(item.language, f(item.word), item.undoneTo?.let(f), item.fixedTo?.let(f))) DataActionResult.Done() else DataActionResult.Failed
        }

    override fun personalDetails(): List<PersonalItem>? =
        runCatching { actions.personalDetails().map { PersonalItem(it.kind, it.value) } }.getOrNull()

    override fun forgetPersonal(item: PersonalItem): DataActionResult =
        attempt { if (actions.forgetPersonal(item.kind, item.value)) DataActionResult.Done() else DataActionResult.Failed }

    override fun clearPersonal(): DataActionResult = attempt { actions.clearPersonal(); DataActionResult.Done() }

    override fun clear(): DataActionResult = attempt { actions.clearAll(); DataActionResult.Done() }

    override fun clearCorrections(): DataActionResult = attempt { actions.clearCorrections(); DataActionResult.Done() }

    override fun export(out: OutputStream): DataActionResult =
        attempt { DataActionResult.Done(notice = if (actions.exportCounted(out).ownLeftOut) R.string.ui_own_export_left_out else 0) }

    override fun import(input: InputStream): DataActionResult =
        attempt {
            val c = actions.importCounted(input)
            DataActionResult.Done(importMessage(c), notice = if (c.ownUnreadable) R.string.ui_own_import_not_added else 0)
        }

    override fun ownWords(): OwnWords? = runCatching { actions.ownWords() }.getOrNull()

    override fun ownWordsUnreadable(): Boolean = actions.ownWordsUnreadable()

    override fun changeOwnWords(change: (OwnWords) -> OwnWords): DataActionResult = attempt { actions.changeOwnWords(change); DataActionResult.Done() }

    override fun clearOwnWords(): DataActionResult = attempt { actions.clearOwnWords(); DataActionResult.Done() }

    companion object {
        private fun shown(language: String): (String) -> String = when (language) {
            "ko" -> { w -> io.github.namanwtf.kaon.ime.cjk.Hangul.compose(w) }
            in io.github.namanwtf.kaon.ime.cjk.Cjk.LEARNED_LANGUAGES -> { w -> io.github.namanwtf.kaon.ime.cjk.Cjk.learnedShown(w) }
            else -> { w -> w }
        }

        private fun stored(language: String): (String) -> String = when (language) {
            "ko" -> { w -> io.github.namanwtf.kaon.ime.cjk.Hangul.keys(w) }
            in io.github.namanwtf.kaon.ime.cjk.Cjk.LEARNED_LANGUAGES -> { w -> io.github.namanwtf.kaon.ime.cjk.Cjk.learnedStored(w) }
            else -> { w -> w }
        }

        /** "12 words", and the own words and shortcuts when the backup brought any ("12 words, 3 shortcuts"). */
        internal fun importMessage(c: ImportCount): String {
            val words = c.words + c.ownWords
            val parts = ArrayList<String>()
            if (words > 0 || c.shortcuts == 0) parts += if (words == 1) "1 word" else "$words words"
            if (c.shortcuts > 0) parts += if (c.shortcuts == 1) "1 shortcut" else "${c.shortcuts} shortcuts"
            return parts.joinToString(", ")
        }


    }

    private inline fun attempt(block: () -> DataActionResult): DataActionResult =
        try {
            block()
        } catch (e: LearnedDataUnavailable) {
            DataActionResult.Unavailable
        } catch (e: Exception) {
            DataActionResult.Failed
        }
}
