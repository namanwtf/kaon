package io.github.namanwtf.kaon.spell

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.service.textservice.SpellCheckerService
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import io.github.namanwtf.kaon.directboot.AppStorage

/**
 * Kaon as Android's spell checker (Settings, System, Languages and input, Spell checker): the red underlines and the
 * suggestions apps show for text fields, from Kaon's own dictionaries and auto-correct engine, on the phone, offline.
 * See docs/SPELLCHECK.md.
 *
 * Android binds this service only after the first unlock after a restart (it is not direct boot aware; only the keyboard
 * service is), and calls the sessions on its binder threads, never the main thread. A session answers nothing while the
 * phone is still locked, in a field where nothing may be learned ([SpellCheckGate]), or if anything goes wrong: the
 * keyboard runs in the same process, so nothing here may ever take it down.
 *
 * Privacy: the text other apps send is looked at word by word in memory and dropped with the answer. Nothing of it is learned,
 * written, logged or sent anywhere. Any app may open a session without a permission, so nothing the user taught Kaon is ever
 * in an answer: suggestions come from the shipped dictionaries only, and learned words count as words only behind
 * "Spell checker: accept my learned words" (off by default; see [SpellLexicon] and [SpellResources]).
 */
class KaonSpellCheckerService : SpellCheckerService() {

    override fun createSession(): Session = KaonSpellSession(applicationContext)

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching { SpellResources.get(this).trimMemory() }
        }
    }
}

/**
 * One app's spell checking session, in the language Android chose for it ([getLocale]: the spell checker language in Android's
 * settings, or the system language).
 */
internal class KaonSpellSession(
    private val context: Context,
    /** The checker; the service's reads Kaon's words, a test gives its own. */
    private val make: (Context) -> Pair<KaonSpellChecker, SpellResources?> = { c ->
        val r = SpellResources.get(c)
        // the sentence checks only where an app can show a grammar mistake as one (Android 12 and later)
        KaonSpellChecker(r, grammarShown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) to r
    },
    /** Whether the phone has been unlocked since it started (see [AppStorage]). */
    private val unlocked: (Context) -> Boolean = AppStorage::isUnlocked,
) : SpellCheckerService.Session() {

    @Volatile
    private var language: String? = null

    private var made: Pair<KaonSpellChecker, SpellResources?>? = null

    /** The checker, made on the first request (nothing is read when an app only opens a session). Null while locked. */
    private fun checker(): Pair<KaonSpellChecker, SpellResources?>? {
        if (!unlocked(context)) return null
        synchronized(this) {
            return made ?: make(context).also {
                made = it
                it.second?.sessionOpened()
            }
        }
    }

    override fun onCreate() {
        // the locale Android hands this session ("en_US", "hi_ZZ" for Hinglish); none (or a test without Android's session): the
        // first switched-on language of each word's alphabet
        language = try {
            locale
        } catch (_: RuntimeException) {
            null
        }
    }

    override fun onClose() {
        guard(Unit) { made?.second?.sessionClosed() }
    }

    override fun onCancel() {
        // nothing to stop: Android's calls of one session come one after the other (one-way calls on the same binder), so a
        // cancel arrives only once the request before it has been answered. Each request is kept short instead
        // (KaonSpellChecker.Limits.timeBudgetMs).
    }

    override fun onGetSuggestions(textInfo: TextInfo, suggestionsLimit: Int): SuggestionsInfo =
        onGetSuggestionsMultiple(arrayOf(textInfo), suggestionsLimit, false)[0]

    override fun onGetSuggestionsMultiple(textInfos: Array<TextInfo>, suggestionsLimit: Int, sequentialWords: Boolean): Array<SuggestionsInfo> {
        val answers: List<KaonSpellChecker.Answer?> = guard(emptyList()) {
            val (checker, resources) = checker() ?: return@guard emptyList()
            resources?.touch()
            checker.checkWords(textInfos.map { it.text.orEmpty() }, language, suggestionsLimit, sequentialWords)
                .also { resources?.touch() }
        }
        return Array(textInfos.size) { i -> info(answers.getOrNull(i), textInfos[i]) }
    }

    override fun onGetSentenceSuggestionsMultiple(textInfos: Array<TextInfo>, suggestionsLimit: Int): Array<SentenceSuggestionsInfo> {
        val results: List<List<KaonSpellChecker.Placed>> = guard(emptyList()) {
            val (checker, resources) = checker() ?: return@guard emptyList()
            resources?.touch()
            checker.checkSentences(textInfos.map { it.text.orEmpty() }, language, suggestionsLimit)
                .also { resources?.touch() }
        }
        return Array(textInfos.size) { i ->
            val ti = textInfos[i]
            val placed = results.getOrNull(i).orEmpty()
            SentenceSuggestionsInfo(
                Array(placed.size) { k -> info(placed[k].answer, ti) },
                IntArray(placed.size) { k -> placed[k].start },
                IntArray(placed.size) { k -> placed[k].length },
            )
        }
    }

    private fun <T> guard(fallback: T, block: () -> T): T = try {
        block()
    } catch (_: Throwable) {
        fallback // a failure here must never reach the keyboard that shares the process; the app just gets no answer
    }

    companion object {
        /**
         * Android's form of an [answer] for [ti] (its cookie and sequence, so the app can match it): a typo
         * ([SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO], with [SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS] when
         * the first suggestion is what auto-correct would type), a known word ([SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY]:
         * an app removes an old underline), a grammar mistake ([SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR], Android 12
         * and later only, with what should stand there as the recommended suggestion), or no answer (no attribute: not a word to
         * check, or not checked).
         */
        @SuppressLint("InlinedApi") // a grammar verdict is only ever made on Android 12 and later (KaonSpellChecker.grammarShown)
        internal fun info(answer: KaonSpellChecker.Answer?, ti: TextInfo): SuggestionsInfo {
            val attrs = when (answer?.verdict) {
                KaonSpellChecker.Verdict.KNOWN -> SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY
                KaonSpellChecker.Verdict.TYPO -> SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                    (if (answer.recommended) SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS else 0)
                KaonSpellChecker.Verdict.GRAMMAR -> SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR or
                    SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS
                else -> 0
            }
            val suggestions = if (answer?.verdict == KaonSpellChecker.Verdict.TYPO || answer?.verdict == KaonSpellChecker.Verdict.GRAMMAR) answer.suggestions.toTypedArray() else emptyArray()
            return SuggestionsInfo(attrs, suggestions, ti.cookie, ti.sequence)
        }
    }
}
