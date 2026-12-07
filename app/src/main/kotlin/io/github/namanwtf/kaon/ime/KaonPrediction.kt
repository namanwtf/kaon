package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.LearnedSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.vault.Vault
import java.io.File

/**
 * The process-wide prediction objects: the dictionary cache and the learned data. The keyboard service and the settings
 * screen run in one process and must see the same learned data, so both get it from here.
 */
object KaonPrediction {
    private var dictionaries: KdicDictionaries? = null
    private var store: UserDictionaryStore? = null
    private var personal: PersonalDetailsStore? = null

    /**
     * Changes when a learned word is forgotten or everything learned is cleared; with each language's
     * [io.github.namanwtf.kaon.prediction.UserDictionary.wordsVersion] it tells the swipe lexicon to read the words again.
     */
    private val learnedEpoch = java.util.concurrent.atomic.AtomicLong()

    @Synchronized
    fun dictionaries(context: Context): KdicDictionaries =
        dictionaries ?: KdicDictionaries(AssetDictionarySource(context.applicationContext.assets)).also { dictionaries = it }

    /**
     * Learned words live in the app's private `files/learned` folder, sealed (see `Vault` and docs/PRIVACY.md). Clearing
     * everything learned also forgets how the user types ("Learn how you type", [TouchModelStore], in the same folder).
     */
    @Synchronized
    fun learnedData(context: Context): UserDictionaryStore =
        store ?: UserDictionaryStore(File(context.applicationContext.filesDir, "learned"), sealer = Vault.sealer(context)).also {
            store = it
            val app = context.applicationContext
            it.addClearListener(object : UserDictionaryStore.ClearListener {
                override fun onForgotten(word: String) {
                    learnedEpoch.incrementAndGet()
                }

                override fun onClearedAll() {
                    learnedEpoch.incrementAndGet()
                    TouchModelStore.get(app).reset()
                }
            })
        }

    /** The learned email addresses, phone numbers and postal addresses, in the same folder, sealed. */
    @Synchronized
    fun personalDetails(context: Context): PersonalDetailsStore =
        personal ?: PersonalDetailsStore(File(context.applicationContext.filesDir, "learned"), Vault.sealer(context)).also { personal = it }

    /** What the settings screen binds its "clear / export / import learned words" actions to. */
    fun learnedDataActions(context: Context): LearnedDataActions = KaonLearnedDataActions(learnedData(context), personalDetails(context))

    /** The same actions in the form the settings screen takes (see `KaonUiHooks.learnedData`). */
    fun settingsLearnedData(context: Context): io.github.namanwtf.kaon.ui.state.LearnedDataActions =
        SettingsLearnedDataActions(learnedDataActions(context))

    fun suggestionProvider(context: Context): SuggestionProvider =
        KdicSuggestionProvider(dictionaries(context), learnedData(context), loadOnCaller = false)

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
     * The swipe words: the dictionary of the layout's language, and with "Learn names and places" on the user's learned words of
     * that language too (read when the lexicon is built, again in the background whenever the learned words change).
     */
    fun swipeWordSource(context: Context): SwipeWordSource {
        val app = context.applicationContext
        val prefs = KaonPrefs.from(app)
        fun user(languageId: String) = learnedData(app).dictionary(KdicDictionaries.languageOf(languageId))
        return LearnedSwipeWordSource(
            KdicSwipeWordSource(dictionaries(app)),
            enabled = { prefs.learnNames },
            epoch = { languageId -> learnedEpoch.get() + user(languageId).wordsVersion },
            isLearned = { languageId, word -> user(languageId).isLearnedWord(word) },
            learned = { languageId -> user(languageId).learnedWordFrequencies() },
        )
    }
}
