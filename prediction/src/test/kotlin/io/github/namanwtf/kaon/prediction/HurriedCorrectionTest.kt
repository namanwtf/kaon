package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * "More slips caught when typing in a hurry" ([PredictionEngine.predict] with hurried = true, [HurriedCorrection]): it only adds
 * corrections where every rule before it makes none, for a word that is no word, when the taps make the correction likely.
 * Off (hurried false) is the same answer as before for every case here. The keys are a QWERTY page of keys 100 px wide and
 * 150 px high.
 */
class HurriedCorrectionTest {
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val offsets = listOf(0.5f, 1.0f, 2.0f)
    private val w = 100f
    private val h = 150f

    private fun keys(): TapPositions {
        val t = TapPositions()
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) t.addKey(c, (offsets[r] + i) * w, (r + 0.5f) * h, w, h)
        return t
    }

    private fun centre(c: Char): Pair<Float, Float> {
        for ((r, row) in rows.withIndex()) {
            val i = row.indexOf(c)
            if (i >= 0) return (offsets[r] + i) * w to (r + 0.5f) * h
        }
        error("no key $c")
    }

    /** [typed] tapped in the middle of each key, except the letters of [edges] (index to offset in key units). */
    private fun taps(typed: String, edges: Map<Int, Pair<Float, Float>> = emptyMap()): TapPositions {
        val t = keys()
        for ((i, ch) in typed.withIndex()) {
            val c = ch.lowercaseChar()
            val (cx, cy) = centre(c)
            t.putTap(i, c, t.bestKey(c, cx, cy), edges[i]?.first ?: 0f, edges[i]?.second ?: 0f)
        }
        return t
    }

    private val qwerty = neighboursFromRows(rows, offsets)

    private fun dict(lang: String, words: List<Pair<String, Float>>, pairs: Map<String, List<Pair<String, Double>>> = emptyMap()): KdicDictionary =
        KdicDictionary.read(
            KdicWriter.write(
                lang, words.map { WordEntry(it.first, Math.round(it.second * 32)) },
                pairs.mapValues { (_, v) -> v.map { WeightedWord(it.first, KdicWriter.probabilityToWeight(it.second)) } },
            ),
        )

    /** Auto-correct as shipped: Careful auto-correct off (no slip guards), "Catch slips when typing quickly" on. */
    private fun engine(d: KdicDictionary, others: List<KdicDictionary> = emptyList()) =
        PredictionEngine(listOf(d), null, qwerty, PredictionConfig(slipGuards = false, honourReverted = false), spatialGuards = others)

    private fun auto(e: PredictionEngine, typed: String, taps: TouchEvidence?, hurried: Boolean, previous: String? = "the", start: Boolean = false) =
        e.predict(typed, previous, 3, start, taps, 0, strong = true, strongSpace = false, hurried = hurried).autoCorrect?.text

    private val common = listOf(
        "the" to 7.7f, "of" to 7.4f, "and" to 7.4f, "to" to 7.4f, "a" to 7.4f, "in" to 7.3f, "is" to 7.0f, "it" to 7.0f,
        "for" to 7.0f, "you" to 7.0f, "on" to 6.8f, "be" to 6.8f, "at" to 6.7f, "or" to 6.6f, "by" to 6.6f, "we" to 6.7f,
    )

    @Test
    fun aRareWordWhoseSlipsTheTapsShowIsFixed() {
        // "cottages" (Zipf 3.4) is rarer than the rules before correct into; both slips were tapped towards the right keys
        val e = engine(dict("en", common + listOf("cottages" to 3.4f, "cottage" to 3.9f)))
        val t = taps("cittagws", mapOf(1 to (0.4f to 0f), 6 to (0.4f to 0f)))
        assertNull(auto(e, "cittagws", t, hurried = false))
        assertEquals("cottages", auto(e, "cittagws", t, hurried = true))
        // the same letters tapped in the middle of their keys: no slip the taps show, nothing changes
        assertNull(auto(e, "cittagws", taps("cittagws"), hurried = true))
        // without taps (a hardware keyboard, a pasted word) nothing changes either
        assertNull(auto(e, "cittagws", null, hurried = true))
    }

    @Test
    fun aWordTypedInTheMiddleOfItsKeysStays() {
        // a word the dictionary does not know, typed on the key centres, one key away from a frequent word: as before
        val e = engine(dict("en", common + listOf("darkest" to 4.6f, "dataset" to 3.0f, "sunset" to 4.5f)))
        for (typed in listOf("dataser", "sunsey", "kaon")) {
            assertEquals(auto(e, typed, taps(typed), hurried = false), auto(e, typed, taps(typed), hurried = true), typed)
        }
    }

    @Test
    fun aWordThatIsAWordStaysAsBefore() {
        // "foe" after "or", "tor" after "the": real words are not this setting's to change
        val e = engine(dict("en", common + listOf("foe" to 3.6f, "tor" to 3.5f), mapOf("or" to listOf("for" to 0.001))))
        assertEquals(auto(e, "foe", taps("foe", mapOf(2 to (0.4f to 0f))), hurried = false, previous = "or"),
            auto(e, "foe", taps("foe", mapOf(2 to (0.4f to 0f))), hurried = true, previous = "or"))
        assertEquals(auto(e, "tor", taps("tor", mapOf(0 to (-0.4f to 0.4f))), hurried = false),
            auto(e, "tor", taps("tor", mapOf(0 to (-0.4f to 0.4f))), hurried = true))
    }

    @Test
    fun shortWordsNamesAndOtherLanguagesStayAsBefore() {
        val en = dict("en", common + listOf("me" to 7.0f, "vita" to 4.0f, "data" to 5.2f, "niche" to 4.0f, "alert" to 4.5f, "nada" to 3.0f))
        val es = dict("es", listOf("nafa" to 3.0f))
        val e = engine(en, listOf(es))
        // a two-letter word that is no word ("ke" typed with only English: Hinglish), tapped towards "me"
        assertEquals(auto(e, "ke", taps("ke", mapOf(0 to (0.1f to 0.45f))), hurried = false, previous = "alert"),
            auto(e, "ke", taps("ke", mapOf(0 to (0.1f to 0.45f))), hurried = true, previous = "alert"))
        // a capitalised word inside an English sentence is a name, mostly: as before
        for ((typed, wrong) in listOf("Gita" to 0, "Dara" to 2, "Noche" to 1)) {
            val t = taps(typed, mapOf(wrong to (0.45f to 0f)))
            assertEquals(auto(e, typed, t, hurried = false, previous = "met"), auto(e, typed, t, hurried = true, previous = "met"), typed)
        }
        // nor at the start of a sentence, where a name is as likely as anywhere ("Kaja" is no "Naja")
        val naja = engine(dict("de", listOf("der" to 7.5f, "naja" to 4.5f)))
        val kaja = taps("Kaja", mapOf(0 to (0.4f to 0.4f)))
        assertEquals(auto(naja, "Kaja", kaja, hurried = false, previous = null, start = true), auto(naja, "Kaja", kaja, hurried = true, previous = null, start = true))
        // a word of another enabled language is never this setting's slip
        val t = taps("nafa", mapOf(2 to (-0.45f to 0f)))
        assertEquals(auto(e, "nafa", t, hurried = false), auto(e, "nafa", t, hurried = true))
    }

    @Test
    fun aGermanNounWithSlipsIsFixedButAnEnglishNameIsNot() {
        val de = engine(dict("de", listOf("der" to 7.5f, "die" to 7.5f, "von" to 7.0f, "menschen" to 5.9f, "ernährung" to 4.4f), mapOf("von" to listOf("menschen" to 0.01))))
        val t = taps("Mrnschwn", mapOf(1 to (-0.4f to 0f), 6 to (0.4f to 0f)))
        assertNull(auto(de, "Mrnschwn", t, hurried = false, previous = "von"))
        assertEquals("Menschen", auto(de, "Mrnschwn", t, hurried = true, previous = "von"))
        // the same letters in the middle of their keys: no slip the taps show
        assertNull(auto(de, "Mrnschwn", taps("Mrnschwn"), hurried = true, previous = "von"))
        // a name typed with care, in the middle of its keys, one key from a frequent noun, stays ("Birte" is no "Bitte")
        val bitte = engine(dict("de", listOf("der" to 7.5f, "und" to 7.5f, "bitte" to 5.6f), mapOf("und" to listOf("bitte" to 0.01))))
        assertNull(auto(bitte, "Birte", taps("Birte"), hurried = true, previous = "und"))
        assertEquals("Bitte", auto(bitte, "Birte", taps("Birte", mapOf(2 to (0.45f to 0f))), hurried = true, previous = "und"))
        // English capitalises names, not nouns: a capitalised word inside a sentence stays
        val en = engine(dict("en", common + listOf("german" to 4.9f)))
        assertNull(auto(en, "Gernan", taps("Gernan", mapOf(4 to (0.35f to 0f))), hurried = true, previous = "for"))
    }

    @Test
    fun aCloseRunnerUpStopsIt() {
        // "hanj" with the j tapped high, as near the u as the i: "hanu" and "hani" are as likely, no correction is made
        val e = engine(dict("en", common + listOf("hanu" to 3.0f, "hani" to 3.0f)))
        val t = taps("hanj", mapOf(3 to (0f to -0.45f)))
        assertEquals(auto(e, "hanj", t, hurried = false), auto(e, "hanj", t, hurried = true))
    }
}
