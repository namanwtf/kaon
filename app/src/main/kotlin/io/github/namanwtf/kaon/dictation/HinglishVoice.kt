package io.github.namanwtf.kaon.dictation

import android.content.Context
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voicecleanup.HinglishRomaniser
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How one dictation is asked for, and how its text is written before the strip shows it and the field gets it. [PLAIN] is
 * every dictation as in 0.1.13; [HinglishVoice] gives the Hinglish layout its own.
 */
interface DictationStyle {
    /**
     * The options the engine is started with, from the ones the keyboard would use anyway. [readsTextLanguage] says whether the
     * engine in use understands [DictationOptions.textLanguage] (the built-in engine, or a Kaon Voice add-on that says so; an
     * add-on of 0.1.13 or older ignores it); asked only by a style that needs to know (it can look the add-on up).
     */
    fun options(base: DictationOptions, readsTextLanguage: () -> Boolean): DictationOptions = base

    /**
     * The text of a partial ([final] false) or the final transcript as it is shown and inserted. "" drops it; a dropped final
     * counts as hearing nothing (the strip says so, as for silence).
     */
    fun text(transcript: String, final: Boolean): String = transcript

    companion object {
        val PLAIN: DictationStyle = object : DictationStyle {}
    }
}

/**
 * Voice typing on the Hinglish layout (Hindi in Latin letters, `hi-Latn`), with Settings, Voice typing, "Write Hindi voice
 * typing in" on Latin letters (the default). The measurements behind it are in docs/VOICE.md, "Hinglish in Latin letters".
 *
 *  - **The model is asked for Latin letters.** Asked for Hindi ("hi"), the base model writes Hindi speech in Urdu letters
 *    more often than in Devanagari. Asked for English with a short prompt in romanised Hinglish ([PROMPT]), it writes what
 *    was said in Latin letters, Hindi words romanised the way people type them and English words in English. The clean-up
 *    treats the text as Hinglish ([TEXT_LANGUAGE]: Hindi fillers, "bahut bahut" kept, "kya ...?"). Only when the engine
 *    understands [TEXT_LANGUAGE]: an older add-on would clean the text as English, so it gets 0.1.13's request instead.
 *  - **The prompt coming back is dropped.** On noise or a cough Whisper can write its prompt again, whole or its last
 *    sentence ([isEcho]); such a final is not typed. Only in a dictation that sent the prompt, and never a partial.
 *  - **Devanagari that still comes out is written in Latin letters** ([HinglishRomaniser]): each word as Kaon's Hinglish
 *    dictionary spells it ("meeting" for मीटिंग, "accha" for अच्छा), so the words are ones the keyboard knows. With "Detect
 *    the language" on, or with an add-on of 0.1.13, the model is asked as before (no prompt) and only this step applies.
 *  - With Devanagari chosen, or on any other layout: [DictationStyle.PLAIN], exactly as 0.1.13.
 *
 * The word table (`assets/voice/hi-latn-voice.tsv`, about 200 kB) is read on a background thread at the first such dictation
 * and kept; until it is there (a few milliseconds) the spelling rules alone are used. Nothing is read for anyone else.
 */
class HinglishVoice(private val loadTable: () -> Map<String, String>, private val io: Executor) {

    @Volatile
    private var romaniser: HinglishRomaniser? = null
    private val loading = AtomicBoolean(false)

    /** The romaniser with the dictionary's table once it is read, the rules alone until then. */
    val current: HinglishRomaniser get() = romaniser ?: RULES_ONLY

    /**
     * The style of a dictation that starts now: on a layout with [locale] and [script] (the active layout's), with the
     * user's [latin] ("Write Hindi voice typing in", true: Latin letters) and [autoLanguage] ("Detect the language").
     */
    fun style(locale: String, script: String, latin: Boolean, autoLanguage: Boolean): DictationStyle {
        if (!latin || !isHinglish(locale, script)) return DictationStyle.PLAIN
        prepare()
        return Latin(askForLatin = !autoLanguage)
    }

    /** Reads the table on [io] once (a table that cannot be read leaves the rules alone; the next dictation tries again). */
    fun prepare() {
        if (romaniser != null || !loading.compareAndSet(false, true)) return
        try {
            io.execute {
                try {
                    romaniser = HinglishRomaniser(loadTable())
                } catch (_: Throwable) {
                    // a missing or unreadable asset: the rules alone, as before the table was read
                } finally {
                    loading.set(false)
                }
            }
        } catch (_: RuntimeException) { // a refused task
            loading.set(false)
        }
    }

    /** One dictation's style (a new one for every dictation, see [style]). */
    private inner class Latin(private val askForLatin: Boolean) : DictationStyle {
        /** [PROMPT] went to the model in this dictation's options: only then can it come back. */
        @Volatile
        private var promptSent = false

        override fun options(base: DictationOptions, readsTextLanguage: () -> Boolean): DictationOptions {
            if (!askForLatin || !readsTextLanguage()) return base
            promptSent = true
            return base.copy(language = MODEL_LANGUAGE, prompt = PROMPT, textLanguage = TEXT_LANGUAGE)
        }

        override fun text(transcript: String, final: Boolean): String {
            val latin = current.romanise(transcript)
            // the prompt coming back instead of speech (compared after the romaniser, so an echo in Devanagari is caught
            // too); only on the final, so the strip does not blank for a moment, and only when the prompt was sent
            return if (final && promptSent && isEcho(latin)) "" else latin
        }
    }

    companion object {
        /** The language the model is asked for: English, which with [PROMPT] makes it write Hindi in Latin letters. */
        const val MODEL_LANGUAGE = "en"

        /**
         * What the model is shown as the text before the utterance: Hinglish as people type it, spelled as Kaon's Hinglish
         * dictionary spells it, with English words in it. It sets the script and the style, not the words. It says nothing
         * that anyone would send (it describes how the text is written), and its last sentence, the part Whisper repeats,
         * is the least likely thing to be said on its own. Not yet measured on speech (docs/VOICE.md).
         */
        const val PROMPT = "yeh Hindi aur English mein likha hai, jaise chat mein likhte hain. " +
            "Hindi ke words Roman spelling mein, English ke words English spelling mein."

        /** The language the clean-up treats the text as (English and Hindi word lists together). */
        const val TEXT_LANGUAGE = "hinglish"

        /** The table of the dictionary's spellings, in the app's assets (built by tools/voice/build_hinglish_voice.py). */
        const val TABLE_ASSET = "voice/hi-latn-voice.tsv"

        private val RULES_ONLY = HinglishRomaniser()

        /** The Hinglish layout: Hindi (`hi-Latn-IN`) on a layout of Latin letters. */
        fun isHinglish(locale: String, script: String): Boolean =
            locale.substringBefore('-').substringBefore('_').equals("hi", ignoreCase = true) && script.equals("latin", ignoreCase = true)

        private val NOT_A_LETTER = Regex("[^\\p{L}]+")
        private val EH = Regex("eh(?=[^aeiou])")
        private val SENTENCE_END = Regex("[.!?\\u0964\\u0965]")

        /**
         * A word as it is compared for an echo: lower case, and the spellings of one Hinglish word folded together ("theek",
         * "thik"; "mein", "me"; "hain", "hai", "he"; "yeh", "ye"; "rehte", "rahte"; "kuchh", "kuch"; "accha", "acha"). Only
         * for comparing.
         */
        internal fun fold(word: String): String {
            var w = word.lowercase().replace("ee", "i").replace("oo", "u").replace("aa", "a")
            if (w.length > 2 && w.endsWith("n") && w[w.length - 2] in "aeiou") w = w.dropLast(1) // a nasal end: hain, mein
            if (w.length > 1 && w.endsWith("h") && w[w.length - 2] in "aeiou") w = w.dropLast(1) // yeh, wah
            w = w.replace(EH, "ah").replace("ai", "e").replace("ei", "e").replace('w', 'v') // rehte, rahte
            val sb = StringBuilder(w.length)
            for (c in w) if (sb.isEmpty() || sb[sb.length - 1] != c) sb.append(c) // kuchh, accha
            return sb.toString()
        }

        private fun foldedWords(s: String): List<String> = s.split(NOT_A_LETTER).filter { it.isNotEmpty() }.map { fold(it) }

        /** The prompt's sentences, each as its folded words. */
        private val PROMPT_SENTENCES: List<List<String>> =
            PROMPT.split(SENTENCE_END).map { foldedWords(it) }.filter { it.isNotEmpty() }

        /** The runs of the prompt's sentences that end at its last sentence: the last sentence, ..., the whole prompt. */
        private val ECHO_PIECES: List<List<String>> =
            PROMPT_SENTENCES.indices.map { i -> PROMPT_SENTENCES.subList(i, PROMPT_SENTENCES.size).flatten() }

        /**
         * [text] is nothing but the prompt coming back: the whole prompt, or its last sentence (the usual echo), or a run of
         * its sentences that ends with the last one, once or repeated; in any capitals and punctuation, with the usual
         * spelling variants ([fold]). Only words are compared: digits and emoji around words that all match are not read.
         * A sentence or clause of the prompt before the last one ("Jaise chat mein likhte hain."), part of the last sentence,
         * or any word that is not the prompt's, is speech, and kept.
         */
        fun isEcho(text: String): Boolean {
            val words = foldedWords(text)
            if (words.isEmpty()) return false
            val reach = BooleanArray(words.size + 1)
            reach[0] = true
            for (i in words.indices) {
                if (!reach[i]) continue
                for (piece in ECHO_PIECES) {
                    val end = i + piece.size
                    if (end <= words.size && words.subList(i, end) == piece) reach[end] = true
                }
            }
            return reach[words.size]
        }

        /** The keyboard's: the table from the app's assets, read on the `kaon-voice-io` executor ([VoiceReadiness.IO]). */
        fun forKeyboard(context: Context): HinglishVoice {
            val app = context.applicationContext ?: context
            return HinglishVoice({ app.assets.open(TABLE_ASSET).use { HinglishRomaniser.readTable(it) } }, VoiceReadiness.IO)
        }
    }
}
