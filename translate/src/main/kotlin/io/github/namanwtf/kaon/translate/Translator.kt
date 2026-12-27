package io.github.namanwtf.kaon.translate

/**
 * The text side of a translation, around a [TranslationEngine]: what is translated, in which form, and along which route.
 *
 *  - Only the text between the leading and trailing white space is translated; that white space is put back around the result.
 *  - At most [MAX_CHARS] characters: a longer text is refused ([Result.TooLong]), never cut silently. The text the engine is
 *    given (after Hinglish is written in Devanagari, which can be longer) is also refused as too long when it is over
 *    [MAX_ENGINE_BYTES] in UTF-8, the engine's own limit, rather than failing there.
 *  - Hindi typed in Latin letters (Hinglish: "kal milte hain") is first written in Devanagari with [transliterate] (the keyboard's
 *    own Latin-to-Devanagari table), because the Hindi models were trained on Devanagari: in the tests of docs/TRANSLATE.md the
 *    Latin text came back mostly untranslated, the Devanagari one translated.
 *  - Nothing is kept: no cache, no history. The engine's models stay open until the caller closes them.
 */
class Translator(
    private val engine: TranslationEngine,
    private val store: ModelStore,
    private val transliterate: ((String) -> String?)? = null,
) {
    sealed interface Result {
        /** [text] is the translation; [millis] how long the engine took. */
        data class Done(val text: String, val millis: Long) : Result
        data object Empty : Result
        data object TooLong : Result

        /** A model of the route is not on the phone (removed meanwhile, or never downloaded). */
        data object NotInstalled : Result

        /** The engine failed (a damaged file, no memory): [reason] is for the log, never shown with the text. */
        data class Failed(val reason: String) : Result
    }

    fun translate(text: String, from: String, to: String): Result {
        val start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return Result.Empty
        val end = text.indexOfLast { !it.isWhitespace() } + 1
        val core = text.substring(start, end)
        if (core.length > MAX_CHARS) return Result.TooLong
        val route = store.installedRoute(from, to) ?: return Result.NotInstalled
        val typed = if (from == HINDI && transliterate != null) Hinglish.toDevanagari(core, transliterate) else core
        val input = if (from in WITHOUT_SPACES) SentenceGaps.open(typed) else typed
        if (input.toByteArray(Charsets.UTF_8).size > MAX_ENGINE_BYTES) return Result.TooLong
        val t0 = System.nanoTime()
        val out = try {
            engine.translate(input, route)
        } catch (e: TranslationException) {
            return Result.Failed(e.message ?: "engine")
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        val shaped = if (to in WITHOUT_SPACES) SentenceGaps.close(out.trim()) else out.trim()
        return Result.Done(text.substring(0, start) + shaped + text.substring(end), ms)
    }

    companion object {
        const val MAX_CHARS = 2000

        /**
         * The most UTF-8 bytes the native engine takes in one call (`kMaxTextBytes` in kaon_translate_jni.cpp). Only Hinglish
         * can reach it within [MAX_CHARS]: other text is at most 3 bytes a character.
         */
        const val MAX_ENGINE_BYTES = 4 * MAX_CHARS + 8

        const val HINDI = "hi"

        /** The languages written without a space between sentences: Japanese and Chinese ([SentenceGaps]). */
        val WITHOUT_SPACES = setOf("ja", "zh", "zh_hant")
    }
}

/**
 * The space between sentences, for Japanese and Chinese, which have none. The engine splits a text into sentences and puts the
 * gap that followed each in the source after its translation (Firefox tells it the languages; this build does not know them).
 * So "おはようございます。駅はどこですか？" came back "Good morning.Where is the station?", and "Good morning. Where is the
 * station?" in Japanese "おはようございます。 駅はどこですか?" with a space. Before Japanese or Chinese is translated a space is
 * put after each mark that ends a sentence ([open]: "。", "！", "？", and "!" or "?" after a Chinese or Japanese character; the
 * sentences are the same, only the gap is new, and a "!" or "?" that had none now ends one), and the spaces after such marks
 * are taken out of a translation into Japanese or Chinese where a Chinese or Japanese character follows ([close]; after "。",
 * "！", "？" before anything).
 */
object SentenceGaps {
    private const val CJK = "\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff\\uff66-\\uff9f"
    private const val CLOSING = "」』）〕】”’\"')"
    private val END_WITHOUT_GAP = Regex("(?<=[。！？]|[$CJK][!?])(?=[^\\s。！？!?$CLOSING])")
    private val GAP_AFTER_FULL_STOP = Regex("(?<=[。！？])[ \\t\\u00A0\\u3000]+(?=\\S)")
    private val GAP_BEFORE_CJK = Regex("(?<=[!?])[ \\t\\u00A0\\u3000]+(?=[$CJK「『（])")

    fun open(text: String): String = END_WITHOUT_GAP.replace(text, " ")

    fun close(text: String): String = GAP_BEFORE_CJK.replace(GAP_AFTER_FULL_STOP.replace(text, ""), "")
}

/** Hindi in Latin letters, written in Devanagari word by word before it is translated (see [Translator]). */
object Hinglish {
    private val LATIN_WORD = Regex("[A-Za-z]+")

    /** True when [text] has Latin letters and no Devanagari: Hindi typed the Hinglish way. */
    fun isLatinHindi(text: String): Boolean {
        var latin = false
        for (c in text) {
            if (c in 'ऀ'..'ॿ') return false
            if (c in 'a'..'z' || c in 'A'..'Z') latin = true
        }
        return latin
    }

    /**
     * [text] with each Latin word replaced by what [transliterate] writes for it (lower case in), when [text] is Latin Hindi;
     * otherwise [text] as it is. A word [transliterate] cannot write stays as typed. Punctuation, digits and spaces stay.
     */
    fun toDevanagari(text: String, transliterate: (String) -> String?): String {
        if (!isLatinHindi(text)) return text
        return LATIN_WORD.replace(text) { m -> transliterate(m.value.lowercase()) ?: m.value }
    }
}
