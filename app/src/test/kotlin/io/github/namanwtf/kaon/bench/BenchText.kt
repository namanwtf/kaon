package io.github.namanwtf.kaon.bench

import java.io.File

/**
 * The held-out text of Kaon Bench (docs/BENCHMARK.md, "Text"). Every file is CC0 or public domain and none was used to tune
 * Kaon. Sentences are typed one per field; the curly apostrophe is typed as the straight one, as the key types it.
 */
data class BenchCorpus(
    /** Id used in the metric names, such as "en.kaon". */
    val id: String,
    /** The layout the text is typed on (it picks the dictionary). */
    val layoutId: String,
    val locale: String,
    val title: String,
    val sentences: List<String>,
    /** The layouts switched on (the user's languages), [layoutId] first; only it by default. */
    val enabled: List<String> = listOf(layoutId),
)

object BenchText {
    private val dir: File = listOf("../prediction/src/test/resources", "prediction/src/test/resources").map(::File).first { it.isDirectory }

    /** The lines of a resource: '#' lines are comments, and a line starting "## " ends the text (the Hinglish typo pairs). */
    fun lines(name: String): List<String> = File(dir, name).readLines()
        .takeWhile { !it.startsWith("## ") }
        .map { it.trim().replace('’', '\'') }
        .filter { it.isNotEmpty() && !it.startsWith("#") }

    fun corpora(): List<BenchCorpus> = listOf(
        BenchCorpus(
            "en.kaon", "en_qwerty", "en-US", "English, Kaon's held-out chat and prose",
            lines("replay_chat_en.txt") + lines("replay_prose_en.txt") + lines("replay_lower_en.txt"),
        ),
        BenchCorpus("en.cv", "en_qwerty", "en-US", "English, Common Voice sample", lines("bench/cv_en.txt")),
        BenchCorpus("hi-latn", "hi_latn_qwerty", "hi-Latn-IN", "Hinglish, Kaon's held-out messages", lines("hinglish_corpus.txt")),
        BenchCorpus("de.cv", "de_qwertz", "de-DE", "German, Common Voice sample", lines("bench/cv_de.txt")),
        BenchCorpus("fr.cv", "fr_azerty", "fr-FR", "French, Common Voice sample", lines("bench/cv_fr.txt")),
    )

    /**
     * The held-out text of every other language with a layout and a next-word table built from openly licensed text
     * (tools/dicts/fetch_ngrams.py): sentences of the bucket the tables never counted, drawn by tools/bench/make_heldout.py
     * (Common Voice, CC0, filled up with Universal Dependencies sentences where Common Voice has too few), and for Hinglish
     * a sample of the Hinglish-TOP test split (Apache-2.0). German and French are measured in [corpora].
     */
    fun languageCorpora(): List<BenchCorpus> = LANGUAGE_LAYOUTS.map { (lang, layout) ->
        if (lang == "hi-latn") BenchCorpus("hi-latn.htop", layout, "hi-Latn-IN", "Hinglish, Hinglish-TOP test sample", lines("bench/htop_hi-latn.txt"))
        else BenchCorpus("$lang.cv", layout, lang, "$lang, held-out sample", lines("bench/cv_$lang.txt"))
    }

    /** Language and the layout its held-out text is typed on (the layout picks the dictionary). */
    val LANGUAGE_LAYOUTS: List<Pair<String, String>> = listOf(
        "hi-latn" to "hi_latn_qwerty", "es" to "es_qwerty", "it" to "it_qwerty", "pt" to "pt_qwerty", "nl" to "nl_qwerty",
        "sv" to "sv_qwerty", "da" to "da_qwerty", "nb" to "nb_qwerty", "fi" to "fi_qwerty", "pl" to "pl_qwerty",
        "cs" to "cs_qwertz", "ru" to "ru_jcuken", "uk" to "uk_jcuken", "el" to "el_greek", "tr" to "tr_q",
        "he" to "he_standard", "ar" to "ar_standard", "hi" to "hi_inscript", "ca" to "ca_qwerty", "bg" to "bg_bds",
        "hu" to "hu_qwertz", "ro" to "ro_qwerty", "id" to "id_qwerty", "sk" to "sk_qwertz", "sl" to "sl_qwertz",
        "lt" to "lt_qwerty", "lv" to "lv_qwerty", "is" to "is_qwerty",
    )

    /**
     * The languages of the language packs (docs/MULTILANGUAGE.md, "Next-word tables of the language packs"), each on its held-out
     * sample (tools/bench/make_heldout.py), typed with its dictionary and its pack's next-word table (without it:
     * `-Pkaon.benchPackPairs=false`). Measured only by `-Pkaon.benchLanguages=only`, not in the headline numbers.
     */
    fun packCorpora(): List<BenchCorpus> = PACK_LAYOUTS.map { (lang, layout) ->
        BenchCorpus("$lang.cv", layout, lang, "$lang, held-out sample", lines("bench/cv_$lang.txt"))
    }

    val PACK_LAYOUTS: List<Pair<String, String>> = listOf(
        "bn" to "bn_inscript", "mr" to "mr_inscript", "ta" to "ta_inscript", "te" to "te_inscript", "gu" to "gu_inscript",
        "kn" to "kn_inscript", "ml" to "ml_inscript", "pa" to "pa_inscript", "ur" to "ur_standard", "vi" to "vi_qwerty",
        "sh" to "hr_qwertz", "sr" to "sr_cyrillic", "az" to "az_qwerty", "uz" to "uz_qwerty", "sw" to "sw_qwerty",
        "eu" to "eu_qwerty", "gl" to "gl_qwerty", "cy" to "cy_qwerty", "ka" to "ka_qwerty", "hy" to "hy_phonetic",
    )

    /**
     * The tuning split (docs/AUTOCORRECT.md): other Common Voice sentences of the same pools as the held-out samples, none of
     * them in the held-out text. Parameters are chosen on these; the held-out corpora above are for measuring only.
     */
    fun tuneCorpora(): List<BenchCorpus> = listOf(
        BenchCorpus("en.tune", "en_qwerty", "en-US", "English, Common Voice tuning split", lines("bench/tune_cv_en.txt")),
        BenchCorpus("de.tune", "de_qwertz", "de-DE", "German, Common Voice tuning split", lines("bench/tune_cv_de.txt")),
        BenchCorpus("fr.tune", "fr_azerty", "fr-FR", "French, Common Voice tuning split", lines("bench/tune_cv_fr.txt")),
    )

    /** A word as the bench counts it: letters, with apostrophes between letters ("don't", "l'astre"). */
    class Word(val start: Int, val end: Int, val text: String)

    /** A letter or a combining mark (the vowel signs of Devanagari are marks: "है" is one word, not two). */
    private fun isLetterOrMark(c: Char): Boolean = c.isLetter() ||
        Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

    fun isWordChar(s: String, i: Int): Boolean {
        val c = s[i]
        if (isLetterOrMark(c)) return true
        return c == '\'' && i > 0 && s[i - 1].isLetter() && i + 1 < s.length && s[i + 1].isLetter()
    }

    fun words(s: String): List<Word> {
        val out = ArrayList<Word>()
        var i = 0
        while (i < s.length) {
            if (s[i].isLetter()) {
                var j = i
                while (j < s.length && isWordChar(s, j)) j++
                out += Word(i, j, s.substring(i, j))
                i = j
            } else i++
        }
        return out
    }

    /** Two spellings of a word are the same for the bench when they differ only in case or the apostrophe's shape. */
    fun same(a: String, b: String): Boolean = norm(a) == norm(b)

    fun norm(s: String): String = s.replace('’', '\'').lowercase()
}
