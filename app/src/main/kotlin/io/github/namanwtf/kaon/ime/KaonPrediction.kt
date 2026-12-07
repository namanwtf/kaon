package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.gesture.FlickPredictor
import io.github.namanwtf.kaon.gesture.SeedFlickPredictor
import io.github.namanwtf.kaon.ime.swipe.KdicSwipeWordSource
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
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

    @Synchronized
    fun dictionaries(context: Context): KdicDictionaries =
        dictionaries ?: KdicDictionaries(AssetDictionarySource(context.applicationContext.assets)).also { dictionaries = it }

    /** Learned words live in the app's private `files/learned` folder, sealed (see `Vault` and docs/PRIVACY.md). */
    @Synchronized
    fun learnedData(context: Context): UserDictionaryStore =
        store ?: UserDictionaryStore(File(context.applicationContext.filesDir, "learned"), sealer = Vault.sealer(context)).also { store = it }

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

    fun swipeWordSource(context: Context): SwipeWordSource = KdicSwipeWordSource(dictionaries(context))
}
