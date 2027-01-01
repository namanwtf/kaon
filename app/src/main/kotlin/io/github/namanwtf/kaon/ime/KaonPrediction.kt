package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.swipe.ElidedSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.LearnedSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.TranslitSwipeWordSource
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.langpacks.PredictionPacks
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.shortcuts.OwnWordsStore
import io.github.namanwtf.kaon.vault.Vault
import java.io.File

/**
 * The process-wide prediction objects: the dictionary cache and the learned data. The keyboard service and the settings
 * screen run in one process and must see the same learned data, so both get it from here.
 */
object KaonPrediction {
    private var dictionaries: KdicDictionaries? = null
    @Volatile
    private var store: UserDictionaryStore? = null
    private var personal: PersonalDetailsStore? = null

    /** Set with [store]: counts the removals of learned words, for the swipe lexicon ([LearnedEpoch]). */
    private var learnedEpoch: LearnedEpoch? = null

    /**
     * Changes when a learned word is forgotten (in the settings, or by a long press on the strip, also while the language's file
     * is held or not read yet) or everything learned is cleared; with each language's
     * [io.github.namanwtf.kaon.prediction.UserDictionary.wordsVersion] it tells the swipe lexicon to read the words again.
     * [cleared] runs after a clear: what else was learned goes too.
     */
    internal class LearnedEpoch(private val cleared: () -> Unit = {}) : UserDictionaryStore.ClearListener {
        private val count = java.util.concurrent.atomic.AtomicLong()

        fun get(): Long = count.get()

        override fun onForgotten(word: String) {
            count.incrementAndGet()
        }

        override fun onClearedAll() {
            count.incrementAndGet()
            cleared()
        }
    }

    private var translitTables: TranslitTables? = null

    /** The tables of "Hindi (Latin to Devanagari)" and the other transliterating layouts ([Transliteration]), shared by the suggestions and the swipe words. */
    @Synchronized
    fun translitTables(context: Context): TranslitTables =
        translitTables ?: TranslitTables.fromAssetsAndPacks(context.applicationContext).also {
            translitTables = it
            watchPacks()
        }

    /** The dictionaries of the APK and of the language packs on the phone (docs/MULTILANGUAGE.md, "Language packs"). */
    @Synchronized
    fun dictionaries(context: Context): KdicDictionaries =
        dictionaries ?: KdicDictionaries(LanguagePacks.dictionarySource(context)).also {
            dictionaries = it
            watchPacks()
        }

    private var watchingPacks = false

    /**
     * A language pack came or went (Settings, Languages): the dictionaries and tables held are let go, so that the next use
     * reads the pack's file (or finds it gone). Never waits for a read in progress.
     */
    private fun watchPacks() {
        if (watchingPacks) return
        watchingPacks = true
        LanguagePacks.addListener {
            synchronized(this) {
                dictionaries?.release()
                translitTables?.release()
            }
        }
    }

    /**
     * Learned words live in the app's private `files/learned` folder, sealed (see `Vault` and docs/PRIVACY.md). Clearing
     * everything learned also forgets how the user types ("Learn how you type", [TouchModelStore], in the same folder).
     */
    @Synchronized
    fun learnedData(context: Context): UserDictionaryStore =
        store ?: UserDictionaryStore(File(io.github.namanwtf.kaon.directboot.AppStorage.filesDir(context), "learned"), sealer = Vault.sealer(context)).also {
            // never kept when made before the first unlock (its folder would be one that cannot exist, see AppStorage)
            if (!io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)) return it
            store = it
            val app = context.applicationContext
            val epoch = LearnedEpoch { TouchModelStore.get(app).reset() }
            learnedEpoch = epoch
            it.addClearListener(epoch)
            // the user's corrections in a backup being imported are checked as the ones learned here (import runs off the main
            // thread), with dictionaries read for the check only: the keyboard's own stay as they are
            val words = dictionaries(app)
            it.correctionCheck = { language -> importCheck(words, language, KaonPrefs.from(app).enabledLayouts) }
            // every plain file of 0.1.8 goes sealed now, on the key's background thread (also a language no longer enabled)
            it.migratePlainFiles(io.github.namanwtf.kaon.vault.EnvelopeSealer::runInBackground)
            // the words the user added by hand count as learned words that never fade (kept in a file of their own)
            val own = ownWords(app)
            it.ownWords = { language -> own.now().wordsFor(language) }
            own.listeners += Runnable { it.ownWordsChanged() }
        }

    /** The learned-data store if something in this process made it already ([learnedData]), else null: makes nothing. */
    fun learnedDataIfMade(): UserDictionaryStore? = store

    /** The user's own words and text shortcuts (Settings, "Your words and shortcuts"), in the same folder, sealed. */
    fun ownWords(context: Context): OwnWordsStore = OwnWordsStore.get(context)

    /**
     * How the pairs of [language] in an imported backup are checked: against its dictionary and those of the other [enabled]
     * languages of the same alphabet (as the keyboard holds them next to it), all read without changing what the keyboard holds.
     */
    internal fun importCheck(words: KdicDictionaries, language: String, enabled: List<String>): (String, String, io.github.namanwtf.kaon.prediction.UserDictionary) -> Boolean {
        val dict = words.readUnkept(language)
        val script = KdicDictionaries.scriptOf(language)
        val others = if (dict == null) emptyList() else enabled.map { KdicDictionaries.languageOf(it) }.distinct()
            .filter { it != KdicDictionaries.languageOf(language) && KdicDictionaries.scriptOf(it) == script }
            .take(KdicDictionaries.MAX_OTHERS).mapNotNull { words.readUnkept(it) }
        return { typed, meant, imported -> CorrectionRules.importable(typed, meant, dict, imported, others) }
    }

    /** The learned email addresses, phone numbers and postal addresses, in the same folder, sealed. */
    @Synchronized
    fun personalDetails(context: Context): PersonalDetailsStore =
        personal ?: PersonalDetailsStore(File(io.github.namanwtf.kaon.directboot.AppStorage.filesDir(context), "learned"), Vault.sealer(context)).also {
            // never kept when made before the first unlock (see learnedData)
            if (io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)) personal = it
        }

    /** What the settings screen binds its "clear / export / import learned words" actions to. */
    fun learnedDataActions(context: Context): LearnedDataActions = KaonLearnedDataActions(learnedData(context), personalDetails(context), ownWords(context))

    /** The same actions in the form the settings screen takes (see `KaonUiHooks.learnedData`). */
    fun settingsLearnedData(context: Context): io.github.namanwtf.kaon.ui.state.LearnedDataActions =
        SettingsLearnedDataActions(learnedDataActions(context))

    fun suggestionProvider(context: Context): SuggestionProvider = io.github.namanwtf.kaon.ime.cjk.CjkSuggestionProvider(
        TransliteratingSuggestionProvider(
            // the "Better suggestions" downloads on the phone (none unless the user downloaded one), asked on the loading thread
            KdicSuggestionProvider(
                dictionaries(context), learnedData(context), loadOnCaller = false,
                models = { PredictionPacks.model(context, it) }, modelsVersion = { PredictionPacks.version },
            ),
            learnedData(context), translitTables(context), loadOnCaller = false,
        ),
        // the Japanese and Chinese conversion dictionaries of the packs on the phone (docs/CJK.md), mapped when a field starts, and
        // Traditional Chinese's table (zh-hant.kconv); the conversions the user picks are learned words like any other
        conversions = { LanguagePacks.files(context.applicationContext)["$it.kconv"] },
        learned = learnedData(context),
    )

    // ---- before the first unlock after a restart (docs/PRIVACY.md, "Before the first unlock") ----

    /**
     * The suggestions before the first unlock: the dictionaries in the APK only. The learned words cannot be read then (they
     * are in credential-encrypted storage), and nothing typed then is learned: the store keeps nothing
     * ([UserDictionaryStore.inMemory]), so no file of the app is opened.
     */
    fun suggestionProviderBeforeUnlock(context: Context): SuggestionProvider {
        val nothingLearned = UserDictionaryStore.inMemory()
        return io.github.namanwtf.kaon.ime.cjk.CjkSuggestionProvider(
            TransliteratingSuggestionProvider(
                KdicSuggestionProvider(dictionaries(context), nothingLearned, loadOnCaller = false),
                nothingLearned, translitTables(context), loadOnCaller = false,
            ),
            learned = nothingLearned,
        )
    }

    /** The flick-up words before the first unlock: from the dictionaries in the APK only (see [suggestionProviderBeforeUnlock]). */
    fun flickPredictorBeforeUnlock(context: Context): FlickPredictor {
        val dicts = dictionaries(context)
        return KdicFlickPredictor(dicts, UserDictionaryStore.inMemory(), SeedFlickPredictor(KdicSwipeWordSource(dicts)), loadOnCaller = false)
    }

    /**
     * The swipe words before the first unlock: the dictionaries in the APK only, no learned word (see [swipeWordSource]);
     * [elisions] is "Elided words in one swipe" as the keyboard reads its settings then (the app's own preferences cannot be
     * opened before the unlock).
     */
    fun swipeWordSourceBeforeUnlock(context: Context, elisions: () -> Boolean): SwipeWordSource {
        val app = context.applicationContext ?: context
        return ElidedSwipeWordSource(TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries(app)), translitTables(app)), elisions)
    }

    /**
     * The words behind the flick-up gesture: the prediction engine's per-letter best words. For a language without a
     * (readable) dictionary the fallback is the provider's candidates and the swipe word list, which is read from the same
     * dictionaries, so there it yields nothing either.
     */
    fun flickPredictor(context: Context): FlickPredictor {
        val dicts = dictionaries(context)
        return KdicFlickPredictor(dicts, learnedData(context), SeedFlickPredictor(KdicSwipeWordSource(dicts)), loadOnCaller = false)
    }

    /**
     * The swipe words: the dictionary of the layout's language (on "Hindi (Latin to Devanagari)" the Latin spellings of its table,
     * [TranslitSwipeWordSource]), with "Elided words in one swipe" on the glued forms of French, Italian and Catalan
     * ([ElidedSwipeWordSource]), and with "Learn names and places" on the user's learned words of that language too (read when the lexicon is built, again in the background whenever the learned words change).
     */
    fun swipeWordSource(context: Context): SwipeWordSource {
        val app = context.applicationContext
        val prefs = KaonPrefs.from(app)
        val store = learnedData(app)
        val base = ElidedSwipeWordSource(TranslitSwipeWordSource(KdicSwipeWordSource(dictionaries(app)), translitTables(app))) { prefs.swipeElisions }
        // the epoch of this store; a store that is not kept (made before the first unlock) has none: a fresh one, never a crash
        val epoch = synchronized(this) { learnedEpoch?.takeIf { this.store === store } } ?: LearnedEpoch()
        return learnedSwipeWords(store, base, { prefs.learnNames }, epoch)
    }

    /** [swipeWordSource] on [store] and [base]: the swipe threads read the learned words of [store] (never the main thread). */
    internal fun learnedSwipeWords(store: UserDictionaryStore, base: SwipeWordSource, enabled: () -> Boolean, epoch: LearnedEpoch): SwipeWordSource {
        fun user(languageId: String) = store.dictionary(KdicDictionaries.languageOf(languageId))
        return LearnedSwipeWordSource(
            base,
            enabled = enabled,
            epoch = { languageId -> epoch.get() + user(languageId).wordsVersion },
            isLearned = { languageId, word -> user(languageId).isLearnedWord(word) },
            learned = { languageId -> user(languageId).learnedWordFrequencies() },
        )
    }
}
