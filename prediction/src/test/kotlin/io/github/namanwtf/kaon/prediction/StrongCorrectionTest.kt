package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * "Stronger correction for fast typing" ([PredictionEngine.predict] with strong = true, [StrongCorrection]): it only adds
 * corrections where the rules of 0.1.33 make none, and only where the taps or the language make the slip plain. Off (strong
 * false) is the same answer as before for every case here. The keys are a QWERTY page of keys 100 px wide and 150 px high.
 */
class StrongCorrectionTest {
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

    /** Each letter tapped at (dx, dy) key units from the centre of the key that typed it. */
    private fun word(vararg taps: Triple<Char, Float, Float>): TapPositions {
        val t = keys()
        for ((i, tap) in taps.withIndex()) {
            val c = tap.first.lowercaseChar()
            val (cx, cy) = centre(c)
            t.putTap(i, c, t.bestKey(c, cx, cy), tap.second, tap.third)
        }
        return t
    }

    /** [typed] tapped in the middle of each key, except the letters of [edges] (index to offset). */
    private fun taps(typed: String, edges: Map<Int, Pair<Float, Float>> = emptyMap()): TapPositions =
        word(*typed.mapIndexed { i, c -> Triple(c, edges[i]?.first ?: 0f, edges[i]?.second ?: 0f) }.toTypedArray())

    private val qwerty = neighboursFromRows(rows, offsets)

    private fun dict(words: List<Pair<String, Float>>, pairs: Map<String, List<Pair<String, Double>>> = emptyMap()): KdicDictionary =
        KdicDictionary.read(
            KdicWriter.write(
                "en", words.map { WordEntry(it.first, Math.round(it.second * 32)) },
                pairs.mapValues { (_, v) -> v.map { WeightedWord(it.first, KdicWriter.probabilityToWeight(it.second)) } },
            ),
        )

    /** Auto-correct as shipped: Careful auto-correct off (no slip guards). */
    private fun engine(d: KdicDictionary) = PredictionEngine(listOf(d), null, qwerty, PredictionConfig(slipGuards = false, honourReverted = false))

    private fun auto(e: PredictionEngine, typed: String, taps: TouchEvidence?, strong: Boolean, previous: String? = null, start: Boolean = false) =
        e.predict(typed, previous, 3, start, taps, 0, strong).autoCorrect?.text

    private val common = listOf(
        "the" to 7.7f, "of" to 7.4f, "and" to 7.4f, "to" to 7.4f, "in" to 7.3f, "is" to 7.0f, "it" to 7.0f, "for" to 7.0f,
        "you" to 7.0f, "on" to 6.8f, "be" to 6.8f, "at" to 6.7f, "or" to 6.6f, "by" to 6.6f, "as" to 6.8f, "we" to 6.7f,
        "data" to 5.2f, "set" to 5.4f, "best" to 5.8f, "way" to 6.0f, "german" to 5.0f, "germany" to 5.2f, "unity" to 4.0f,
    )

    @Test
    fun aRareLongWordWhoseSlipTheTapsShowIsFixed() {
        // "malignant" is rarer than 0.1.33 corrects into (Zipf 3.8); the u was tapped towards i, not as near as 0.1.33's "spatially sure" rule asks
        val d = dict(common + listOf("malignant" to 3.3f, "benign" to 3.3f))
        val e = engine(d)
        val t = taps("malugnant", mapOf(3 to (0.35f to 0f)))
        assertNull(auto(e, "malugnant", t, strong = false))
        assertEquals("malignant", auto(e, "malugnant", t, strong = true))
        // the same letters tapped in the middle of their keys: the taps do not show a slip, nothing changes
        assertNull(auto(e, "malugnant", taps("malugnant"), strong = true))
        // and without taps (a hardware keyboard, a pasted word): nothing changes either
        assertNull(auto(e, "malugnant", null, strong = true))
    }

    @Test
    fun aTwoLetterSlipNearTheEdgeIsFixed() {
        val e = engine(dict(common))
        // "js": the j tapped towards the i above and to the right of it, near enough for a slip, not so near that 0.1.33's
        // "spatially sure" rule takes it
        val t = taps("js", mapOf(0 to (0.15f to -0.35f)))
        assertNull(auto(e, "js", t, strong = false))
        assertEquals("is", auto(e, "js", t, strong = true))
        assertNull(auto(e, "js", taps("js"), strong = true), "a j tapped in its middle stays")
    }

    @Test
    fun aCapitalisedSlipInsideASentenceIsFixedOnlyWhenTheTapsShowIt() {
        val e = engine(dict(common))
        val t = taps("Gwrman", mapOf(1 to (0.45f to 0f)))
        assertNull(auto(e, "Gwrman", t, strong = false, previous = "a"))
        assertEquals("German", auto(e, "Gwrman", t, strong = true, previous = "a"))
        assertNull(auto(e, "Gwrman", taps("Gwrman"), strong = true, previous = "a"), "a name typed on the key centres is left alone")
    }

    @Test
    fun aOneLetterWordTappedNextToItsKeyIsFixed() {
        val e = engine(dict(common + listOf("i" to 7.1f, "a" to 7.4f)))
        // "I" at the start of a sentence, the o tapped on its left edge towards the i
        val o = taps("O", mapOf(0 to (-0.45f to 0f)))
        assertNull(auto(e, "O", o, strong = false, start = true))
        assertEquals("I", auto(e, "O", o, strong = true, start = true))
        val s = taps("s", mapOf(0 to (-0.45f to 0f)))
        assertEquals("a", auto(e, "s", s, strong = true, previous = "was"))
        assertNull(auto(e, "s", taps("s"), strong = true, previous = "was"), "an s tapped in its middle stays")
        // a capital inside a sentence is an initial ("Jesse L. Lasky") unless the word is itself written with a capital
        assertNull(auto(e, "O", o, strong = true, previous = "Jesse"))
        val english = engine(
            KdicDictionary.read(KdicWriter.write("en", common.map { WordEntry(it.first, Math.round(it.second * 32)) } +
                listOf(WordEntry("i", Math.round(7.1f * 32), WordFlags.PROPER), WordEntry("a", Math.round(7.4f * 32))), emptyMap())),
        )
        assertEquals("I", auto(english, "O", o, strong = true, previous = "and"))
    }

    @Test
    fun aMissedSpaceBetweenFrequentWordsIsPutBack() {
        val d = dict(common, mapOf("of" to listOf("the" to 0.25), "data" to listOf("set" to 0.02), "german" to listOf("unity" to 0.01)))
        val e = engine(d)
        assertNull(auto(e, "ofthe", null, strong = false))
        assertEquals("of the", auto(e, "ofthe", null, strong = true))
        assertEquals("Of the", auto(e, "Ofthe", null, strong = true, start = true))
        // an unknown compound of two ordinary words stays as typed
        assertNull(auto(e, "dataset", null, strong = true))
        // the space tapped high on the bottom row: the b was tapped low, towards the space bar
        val t = taps("germanbunity", mapOf(6 to (0f to 0.4f)))
        assertEquals("german unity", auto(e, "germanbunity", t, strong = true))
        assertNull(auto(e, "germanbunity", taps("germanbunity"), strong = true), "a b tapped in its middle is a letter")
    }

    @Test
    fun aWordOfAnyEnabledLanguageOrALearnedWordIsNeverTouched() {
        val d = dict(common + listOf("malignant" to 3.3f))
        val other = KdicDictionary.read(KdicWriter.write("de", listOf(WordEntry("malugnant", 64))))
        val e = PredictionEngine(listOf(d), null, qwerty, PredictionConfig(slipGuards = false), otherLanguages = listOf(other))
        assertNull(auto(e, "malugnant", taps("malugnant", mapOf(3 to (0.35f to 0f))), strong = true))
        val user = UserDictionary(true) { 20000L }
        repeat(3) { user.learnTypedWord("Gwrman", knownInDictionary = false) }
        val withUser = PredictionEngine(listOf(d), user, qwerty, PredictionConfig(slipGuards = false))
        assertNull(auto(withUser, "Gwrman", taps("Gwrman", mapOf(1 to (0.45f to 0f))), strong = true, previous = "a"))
    }
}
