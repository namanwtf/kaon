package io.github.namanwtf.kaon.writing

/**
 * What the checks of a suggestion need to know about Hindi as people type it (docs/WRITING_HELP.md, "Hinglish and Hindi"):
 * Hinglish, Hindi in Latin letters, is not English, so a Hinglish answer to a Hinglish text is no translation; Hindi in
 * Devanagari stays in Devanagari; and "Bhai", "Yaar" or "Kal" written with a capital is a word of the text, not a name.
 */
object WritingScript {
    /** Hinglish's commonest words: what tells a Hinglish text, or answer, from an English one. */
    private val HINGLISH = (
        "hai hain kya kyu kyun kyon nahi nahin na bahut thoda yaar bhai bhaiya didi kal aaj milte ho hoon hu hun ka ki ke ko se " +
            "mein main mera meri mere tera teri tere tu tum tumhe tumko tujhe mujhe aap aapka aapki aapko apna apni raha rahi rahe " +
            "karo kar karna karu karun karega karoge karenge kiya kiye diya de dena do bol bolo bata batao pata kuch sab sabko kab " +
            "kaha kahan kaise kaun abhi tak din baje baat ghar aana aa aaya aayi gaya gayi gaye chalein chalo chal jaldi paise " +
            "wapas chup bakwas pagal dimag kharab ye yeh woh vo aur lekin par toh bhi hi jab phir ek mat kitna itna accha acha " +
            "theek thik ji sakte sakta sakti chahiye wala wali waale hum humein unko usko inko kyunki khana khaana khaya " +
            "pahuch pahunch gussa ruk ruko suno dekho dekh samajh haan"
        ).split(' ').toHashSet()

    /** Ways to address someone ("Bhai", "Sir", "Bro"): capitalised inside a sentence, still not a name that could be lost. */
    private val ADDRESS = "bhai bhaiya didi di yaar ji sir madam maam bro dude boss beta uncle aunty dost".split(' ').toHashSet()

    /**
     * Insults and swear words as typed in India, in Latin letters and in Devanagari, and English's: a Formal or Friendlier
     * suggestion that still has one is not the polite version of the text.
     */
    private val INSULTS = (
        "chutiya chutiye chutiyapa saala saale sala sali kamina kamine kameena harami haramkhor pagal bewakoof bewkoof bakwas " +
            "bakchodi ullu patthe gadha gadhe gadhi kutta kutte kutiya idiot idiots stupid dumb moron useless wtf bloody " +
            "पागल बकवास चुतिया चूतिया कमीना कमीने बेवकूफ़ बेवकूफ उल्लू गधा गधे हरामी साला साले कुत्ते"
        ).split(' ').toHashSet()

    private val WORD = Regex("[\\p{L}\\p{M}']+")

    /** The insults of [text] (lowercase), if any. */
    fun insults(text: String): Set<String> = WORD.findAll(text.lowercase()).map { it.value }.filter { it in INSULTS }.toSet()

    /** How many words in Latin letters [text] has. */
    fun latinWords(text: String): Int = LATIN_WORD.findAll(text.lowercase()).count()

    private val LATIN_WORD = Regex("[a-z']+")
    private val DEVANAGARI = Regex("[\\u0900-\\u097F]")
    private val LETTER = Regex("[\\p{L}\\p{M}]")

    /** The share of [text]'s Latin words that are Hinglish's commonest (0 for English, about 0.3 and more for Hinglish). */
    fun hinglish(text: String): Double {
        val w = LATIN_WORD.findAll(text.lowercase()).map { it.value }.toList()
        return if (w.isEmpty()) 0.0 else w.count { it in HINGLISH }.toDouble() / w.size
    }

    /** Whether [text] is Hinglish: enough of its words are Hindi's, written in Latin letters. */
    fun isHinglish(text: String): Boolean = hinglish(text) >= 0.3

    /** The share of [text]'s letters that are Devanagari. */
    fun devanagari(text: String): Double {
        val all = LETTER.findAll(text).count()
        return if (all == 0) 0.0 else DEVANAGARI.findAll(text).count().toDouble() / all
    }

    /**
     * Whether [suggestion] left the script of [original]: Hindi in Devanagari given back in Latin letters (a translation or
     * a transliteration), or a Latin text given back in Devanagari.
     */
    fun scriptChanged(original: String, suggestion: String): Boolean {
        val a = devanagari(original)
        val b = devanagari(suggestion)
        return (a >= 0.5 && b < 0.25) || (a < 0.1 && b >= 0.5)
    }

    /** Whether [word], written with a capital inside a sentence, is a word of the language or a way to address someone. */
    fun notAName(word: String): Boolean {
        val w = word.lowercase()
        return w in ADDRESS || w in HINGLISH
    }
}
