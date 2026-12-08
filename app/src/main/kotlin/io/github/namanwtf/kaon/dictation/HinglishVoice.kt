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
     * The options the engine is started with, from the ones the keyboard would use anyway. [readsTextLanguage]: the engine in
     * use understands [DictationOptions.textLanguage] (the built-in engine, or a Kaon Voice add-on that says so; an add-on of
     * 0.1.13 or older ignores it).
     */
    fun options(base: DictationOptions, readsTextLanguage: Boolean): DictationOptions = base

    /**
     * The text of a partial or final transcript as it is shown and inserted. "" drops it; a dropped final counts as hearing
     * nothing (the strip says so, as for silence).
     */
    fun text(transcript: String): String = transcript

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
 *  - **The prompt coming back is dropped.** On noise or a cough Whisper can write its prompt again, whole or its end
 *    ([isEcho]); such a transcript is not typed.
 *  - **Devanagari that still comes out is written in Latin letters** ([HinglishRomaniser]): each word as Kaon's Hinglish
 *    dictionary spells it ("meeting" for मीटिंग, "accha" for अच्छा), so the words are ones the keyboard knows. With "Detect
 *    the language" on, the model is asked as the user chose ("auto", no prompt) and only this step applies.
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

    private inner class Latin(private val askForLatin: Boolean) : DictationStyle {
        override fun options(base: DictationOptions, readsTextLanguage: Boolean): DictationOptions =
            if (askForLatin && readsTextLanguage) base.copy(language = MODEL_LANGUAGE, prompt = PROMPT, textLanguage = TEXT_LANGUAGE) else base

        override fun text(transcript: String): String {
            val latin = current.romanise(transcript)
            // the prompt, whole or its end, is what the model writes when it heard nothing it could read (compared after the
            // romaniser, so an echo in Devanagari is caught too); checked even when the prompt was not sent: it costs nothing
            return if (isEcho(latin)) "" else latin
        }
    }

    companion object {
        /** The language the model is asked for: English, which with [PROMPT] makes it write Hindi in Latin letters. */
        const val MODEL_LANGUAGE = "en"

        /**
         * What the model is shown as the text before the utterance: Hinglish as people type it, spelled as Kaon's Hinglish
         * dictionary spells it, with English words in it. It sets the script and the style, not the words. It says nothing
         * that anyone would send (it describes how the text is written), so an echo the check misses is not a message.
         */
        const val PROMPT = "yeh Hindi aur English mein likha hai, jaise chat mein likhte hain. kuch words English mein hi rehte hain."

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
        private val CLAUSE_END = Regex("[,.!?;:\\u0964\\u0965]")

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

        /** The prompt's words, folded, and where its clauses start and end (indexes into the words). */
        private val PROMPT_WORDS: List<String>
        private val CLAUSE_STARTS: Set<Int>
        private val CLAUSE_ENDS: Set<Int>

        init {
            val words = ArrayList<String>()
            val starts = HashSet<Int>()
            val ends = HashSet<Int>()
            for (clause in PROMPT.split(CLAUSE_END)) {
                val w = foldedWords(clause)
                if (w.isEmpty()) continue
                starts += words.size
                words += w
                ends += words.size
            }
            PROMPT_WORDS = words
            CLAUSE_STARTS = starts
            CLAUSE_ENDS = ends
        }

        /** The shortest end of the prompt, in words, that counts as an echo when it does not start a clause. */
        private const val MIN_TAIL = 4

        /**
         * [text] is nothing but the prompt coming back: one or more pieces of it, each a run of whole clauses or sentences
         * ("Kuch words English mein hi rehte hain."), or the prompt's last words ("English mein hi rehte hain", at least
         * [MIN_TAIL] words), in any capitals and punctuation and with the usual spelling variants ([fold]). Words of the prompt
         * inside anything else, or a short piece of it ("rehte hain"), are kept.
         */
        fun isEcho(text: String): Boolean {
            val words = foldedWords(text)
            if (words.isEmpty()) return false
            val n = words.size
            val reach = BooleanArray(n + 1)
            reach[0] = true
            for (i in 0 until n) {
                if (!reach[i]) continue
                for (a in PROMPT_WORDS.indices) {
                    if (PROMPT_WORDS[a] != words[i]) continue
                    var len = 0
                    while (i + len < n && a + len < PROMPT_WORDS.size && PROMPT_WORDS[a + len] == words[i + len]) {
                        len++
                        val b = a + len
                        val whole = a in CLAUSE_STARTS && b in CLAUSE_ENDS
                        val tail = b == PROMPT_WORDS.size && len >= MIN_TAIL
                        if (whole || tail) reach[i + len] = true
                    }
                }
            }
            return reach[n]
        }

        /** The keyboard's: the table from the app's assets, read on the `kaon-voice-io` executor ([VoiceReadiness.IO]). */
        fun forKeyboard(context: Context): HinglishVoice {
            val app = context.applicationContext ?: context
            return HinglishVoice({ app.assets.open(TABLE_ASSET).use { HinglishRomaniser.readTable(it) } }, VoiceReadiness.IO)
        }
    }
}
