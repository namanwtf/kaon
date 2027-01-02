package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Stronger correction for fast typing" changes no correct word that 0.1.33 leaves alone: sentences with words a review of the
 * setting found it changed (Hinglish and German words split in two, one-letter words, names inside a sentence, rare words next
 * to a frequent one), typed on the shipped dictionaries with the setting on and off, must end the same. "On" is the
 * default of today, with "More slips caught when typing in a hurry" on too; "off" is 0.1.33 (both off). Each sentence is typed
 * on the key centres, and again with each letter that differs from the wrong word the review saw tapped 0.4 key towards that
 * word's letter (and, for a split, the bottom-row letters tapped 0.3 key low, where a space tapped high would land).
 */
class StrongCorrectionReviewTest {

    private class Case(
        val layout: String, val sentence: String, val word: String, val wrong: String, val enabled: List<String> = listOf(layout),
        /** Pushed taps also land low, as a thumb's do (the bench's n3 offset is about 0.21 of a key down). */
        val low: Boolean = false,
    )

    private fun hinglish(sentence: String, word: String, wrong: String) =
        listOf(Case("hi_latn_qwerty", sentence, word, wrong), Case("en_qwerty", sentence, word, wrong, listOf("en_qwerty", "hi_latn_qwerty")))

    private val cases: List<Case> = buildList {
        // a missed space put back inside a correct word of a language that joins words
        addAll(hinglish("mera kaam hogaya", "hogaya", "ho gaya"))
        addAll(hinglish("kyahua bhai", "kyahua", "kya hua"))
        addAll(hinglish("wo nahihai yahan", "nahihai", "nahi hai"))
        addAll(hinglish("sab theekhai", "theekhai", "theek hai"))
        addAll(hinglish("ye acchahai", "acchahai", "accha hai"))
        addAll(hinglish("jaldise aao", "jaldise", "jaldi se"))
        addAll(hinglish("kabhibhi nahi", "kabhibhi", "kabhi bhi"))
        addAll(hinglish("kuchbhi bolo", "kuchbhi", "kuch bhi"))
        add(Case("de_qwertz", "ein nachkommendes Problem", "nachkommendes", "nachkommen des"))
        add(Case("de_qwertz", "der gründender Partner", "gründender", "gründen der"))
        add(Case("de_qwertz", "ein anliegender Raum", "anliegender", "anliegen der"))
        add(Case("de_qwertz", "ein öffnendes Fenster", "öffnendes", "öffnen des"))
        add(Case("de_qwertz", "die erhöhenden Kosten", "erhöhenden", "erhöhen den"))
        add(Case("de_qwertz", "die zeigenden Hände", "zeigenden", "zeigen den"))
        add(Case("de_qwertz", "die besuchenden Gäste", "besuchenden", "besuchen den"))
        add(Case("de_qwertz", "ein gestaltender Wille", "gestaltender", "gestalten der"))
        add(Case("de_qwertz", "ein ehrendes Andenken", "ehrendes", "ehren des"))
        add(Case("sl_qwertz", "sonce zatone zvečer", "zatone", "zato ne"))
        // Hinglish two-letter words typed with only English, by a thumb: the taps low and towards a letter of an English word
        for ((sentence, word, wrong) in listOf(
            Triple("Eagles concert alert ke kiye location ko Pull up kare", "ke", "me"),
            Triple("is hafte ke liye mere sabhi alarms ko display karo", "ke", "me"),
            Triple("call ke baad milte hain", "ke", "me"),
            Triple("unki baat ki thi", "ki", "mi"),
            Triple("ghar ko jao", "ko", "lo"),
            Triple("kal se shuru karte hain", "se", "we"),
            Triple("kaam ho gaya", "ho", "go"),
            Triple("abhi na bolo", "na", "ma"),
            Triple("ye kya hai", "ye", "te"),
            Triple("wo aa raha hai", "wo", "so"),
            Triple("main hi aaunga", "hi", "ji"),
        )) add(Case("en_qwerty", sentence, word, wrong, low = true))
        // a word of a language that is not enabled: Spanish typed with only English
        add(Case("en_qwerty", "Los dos disfrutaron muchas noches", "muchas", "much as"))
        add(Case("en_qwerty", "Muchas de estas estaciones", "Muchas", "Much as"))
        // one-letter words
        add(Case("en_qwerty", "O negative blood", "O", "I"))
        add(Case("en_qwerty", "my blood is type O.", "O", "I"))
        add(Case("en_qwerty", "the letter s is next", "s", "a"))
        add(Case("en_qwerty", "see s) below", "s", "a"))
        add(Case("en_qwerty", "music by J. S. Bach", "S", "A"))
        add(Case("en_qwerty", "now press q to quit", "q", "a"))
        add(Case("ca_qwerty", "el número u és petit", "u", "i"))
        add(Case("sl_qwertz", "vitamin C je dober", "C", "V"))
        // rare real words next to a frequent one
        add(Case("en_qwerty", "friend or foe", "foe", "for"))
        add(Case("en_qwerty", "friend and foe", "foe", "for"))
        add(Case("en_qwerty", "open the tor browser", "tor", "for"))
        add(Case("en_qwerty", "please use npm here", "npm", "nom"))
        add(Case("en_qwerty", "please use npm here", "npm", "bpm"))
        add(Case("en_qwerty", "please use npm here", "npm", "mom"))
        add(Case("en_qwerty", "please use npm here", "npm", "non"))
        add(Case("en_qwerty", "please use npm here", "npm", "jpn"))
        add(Case("en_qwerty", "miss you my bae", "bae", "bad"))
        add(Case("en_qwerty", "we train at the dojo", "dojo", "soho"))
        add(Case("en_qwerty", "we train at the dojo", "dojo", "dino"))
        add(Case("es_qwerty", "la casa de von Humboldt", "von", "con"))
        // names inside a sentence
        add(Case("en_qwerty", "I met Gita today", "Gita", "Vita"))
        add(Case("en_qwerty", "I met Dara today", "Dara", "Data"))
        add(Case("en_qwerty", "I met Uma today", "Uma", "Una"))
        add(Case("en_qwerty", "we saw Noche last night", "Noche", "Niche"))
        add(Case("en_qwerty", "we ate at Hace last night", "Hace", "Have"))
        add(Case("es_qwerty", "y Cada uno sabe", "Cada", "Casa"))
    }

    private fun type(typist: Typist, c: Case, pushed: Boolean): String {
        val corpus = BenchCorpus("review", c.layout, c.layout.substringBefore('_'), "review", listOf(c.sentence), c.enabled)
        val f = typist.Field(corpus)
        val board = typist.board(c.layout)
        val g = board.g
        val bottom = board.layout.keys.indices.filter { g.keyHeight(it) > 0f }.maxOf { g.centerY(it) }
        val start = Regex("(?<![\\p{L}])" + Regex.escape(c.word) + "(?![\\p{L}])").find(c.sentence)!!.range.first
        for ((i, ch) in c.sentence.withIndex()) {
            val k = if (ch.isLetter()) board.keyOf(ch.lowercaseChar().toString()) else -1
            if (k < 0) {
                f.key(ch)
                continue
            }
            var x = g.centerX(k)
            var y = g.centerY(k)
            val j = i - start
            if (pushed && c.low) y += 0.21f * g.keyHeight(k)
            if (pushed && j in c.word.indices) {
                if (' ' in c.wrong) {
                    if (g.centerY(k) >= bottom - 1f) y += 0.3f * g.keyHeight(k)
                } else if (c.wrong.length == c.word.length && c.wrong[j].lowercaseChar() != ch.lowercaseChar()) {
                    val t = board.keyOf(c.wrong[j].lowercaseChar().toString())
                    if (t >= 0) {
                        x += 0.4f * (g.centerX(t) - x)
                        y += 0.4f * (g.centerY(t) - y)
                    }
                }
            }
            f.tap(ch, k, x, y)
        }
        f.key(' ')
        return f.text
    }

    @Test
    fun noWordTheReviewFoundIsChanged() {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val on = Typist(dictionaries, PredictionTestSupport.tempDir(), strong = true)
        val off = Typist(dictionaries, PredictionTestSupport.tempDir(), strong = false, hurried = false)
        val wrong = ArrayList<String>()
        for (c in cases) for (pushed in listOf(false, true)) {
            val a = type(on, c, pushed)
            val b = type(off, c, pushed)
            if (a != b) wrong += "${c.layout} ${c.enabled} pushed=$pushed: on \"$a\", off \"$b\""
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun theReviewSentencesStayAsTyped() {
        // on the key centres the typed words themselves stay (0.1.33 keeps them too)
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val on = Typist(dictionaries, PredictionTestSupport.tempDir(), strong = true)
        val changed = ArrayList<String>()
        for (c in cases) {
            val got = type(on, c, pushed = false)
            if (c.word !in got.split(' ', '.', ')')) changed += "${c.layout} ${c.enabled}: \"${c.sentence}\" -> \"$got\""
        }
        assertEquals(emptyList(), changed)
    }
}
