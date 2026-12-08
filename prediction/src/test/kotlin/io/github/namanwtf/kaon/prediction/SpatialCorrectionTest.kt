package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spatial auto-correct: candidate words scored with where each letter was tapped ([TapPositions], [TouchEvidence]) next to the
 * word frequencies. The keys are a QWERTY page of keys 100 px wide and 150 px high, without gaps.
 */
class SpatialCorrectionTest {
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val offsets = listOf(0.5f, 1.0f, 2.0f)
    private val w = 100f
    private val h = 150f

    /** A QWERTY page. */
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

    /** Records the word: each letter tapped at ([dx], [dy]) key units from the centre of the key it typed. */
    private fun TapPositions.word(vararg taps: Triple<Char, Float, Float>): TapPositions {
        clearTaps()
        for ((i, tap) in taps.withIndex()) {
            val (cx, cy) = centre(tap.first)
            val slot = bestKey(tap.first, cx, cy)
            putTap(i, tap.first, slot, tap.second, tap.third)
        }
        return this
    }

    private fun at(c: Char, dx: Float = 0f, dy: Float = 0f) = Triple(c, dx, dy)

    private fun dict(vararg words: Pair<String, Float>): KdicDictionary =
        KdicDictionary.read(KdicWriter.write("en", words.map { WordEntry(it.first, Math.round(it.second * 32)) } + FILLER))

    private val qwerty = neighboursFromRows(rows, offsets)

    private fun engine(d: KdicDictionary, config: PredictionConfig = PredictionConfig()) = PredictionEngine(listOf(d), null, qwerty, config)

    @Test
    fun aTapBetweenTwoKeysPicksTheWordTheLanguageModelPrefers() {
        // the tap lands where t, y and g meet: closest to g (it typed "gap", not a word here), as far from t as from y
        // (auto-correct as shipped: Careful auto-correct off. With it on, a short word's first letter is only corrected when
        // its tap is right at the edge, which this one is not)
        val plain = PredictionConfig(slipGuards = false)
        val tap = keys().word(at('g', 0f, -0.5f), at('a'), at('p'))
        val tapFirst = engine(dict("tap" to 5.0f, "yap" to 3.9f), plain).predict("gap", null, 3, false, tap, 0)
        assertEquals("tap", tapFirst.suggestions[0].text)
        assertEquals("tap", tapFirst.autoCorrect?.text)
        val yapFirst = engine(dict("tap" to 3.9f, "yap" to 5.0f), plain).predict("gap", null, 3, false, tap, 0)
        assertEquals("yap", yapFirst.suggestions[0].text)
        assertEquals("yap", yapFirst.autoCorrect?.text)
        assertEquals("yap", engine(dict("tap" to 3.9f, "yap" to 5.0f)).predict("gap", null, 3, false, tap, 0).suggestions[0].text)
    }

    @Test
    fun aClearTapOnAKeyWinsOverASlightlyLikelierWord() {
        // "gwt": the w was tapped on its edge towards e, the t right in its middle. "gwy" is a little more frequent than "get",
        // so the letters alone (both one neighbouring key away) pick it; where the finger landed says "get"
        val d = dict("get" to 4.6f, "gwy" to 5.0f)
        val letters = engine(d).predict("gwt", null, 3, false)
        assertEquals("gwy", letters.suggestions[0].text)
        val tap = keys().word(at('g'), at('w', 0.45f), at('t'))
        val spatial = engine(d).predict("gwt", null, 3, false, tap, 0)
        assertEquals("get", spatial.suggestions[0].text)
        assertEquals("get", spatial.autoCorrect?.text)
    }

    @Test
    fun lettersWithoutATapFallBackToTheLetters() {
        val d = dict("get" to 4.6f, "gwy" to 5.0f, "tap" to 5.0f)
        val e = engine(d)
        // no letter has a tap (a long press, a flick, a pasted word): exactly the letters-only answer
        val none = keys().apply { putNoTap(0, 'g'); putNoTap(1, 'w'); putNoTap(2, 't') }
        assertEquals(e.predict("gwt", null, 3, false), e.predict("gwt", null, 3, false, none, 0))
        // only the w has a tap, on its edge: the t (no tap) costs what a neighbouring key costs, as before
        val t = keys()
        t.putNoTap(0, 'g')
        val (wx, wy) = centre('w')
        t.putTap(1, 'w', t.bestKey('w', wx, wy), 0.45f, 0f)
        t.putNoTap(2, 't')
        assertTrue(t.penalty(2, 'y').isNaN())
        assertEquals("get", e.predict("gwt", null, 3, false, t, 0).suggestions[0].text)
    }

    @Test
    fun evidenceThatDoesNotSpellTheWordIsNotUsed() {
        val d = dict("get" to 4.6f, "gwy" to 5.0f)
        val e = engine(d)
        val tap = keys().word(at('g'), at('w', 0.45f), at('x'))
        assertEquals(e.predict("gwt", null, 3, false), e.predict("gwt", null, 3, false, tap, 0))
        val short = keys().word(at('g'), at('w', 0.45f))
        assertEquals(e.predict("gwt", null, 3, false), e.predict("gwt", null, 3, false, short, 0))
    }

    @Test
    fun theWordAfterAnElidedArticleUsesItsOwnTaps() {
        val d = KdicDictionary.read(KdicWriter.write("fr", listOf(WordEntry("get", 147), WordEntry("gwy", 160)) + FILLER))
        val t = keys()
        // "l'gwt": the l and the apostrophe come first
        t.putNoTap(0, 'l')
        t.putNoTap(1, '\'')
        val k = keys()
        for ((i, tap) in listOf(at('g'), at('w', 0.45f), at('t')).withIndex()) {
            val (cx, cy) = centre(tap.first)
            t.putTap(i + 2, tap.first, k.bestKey(tap.first, cx, cy), tap.second, tap.third)
        }
        assertEquals("get", PredictionEngine(listOf(d), null, qwerty).predict("gwt", null, 3, false, t, 2).suggestions[0].text)
    }

    @Test
    fun aSplitKeyboardJudgesATapByTheKeysOfItsOwnHalf() {
        // the middle row as drawn: f and g on the left half, a second g and h on the right half, 200 px of gap between
        val split = TapPositions()
        split.addKey('f', 400f, 225f, w, h)
        val gLeft = split.addKey('g', 500f, 225f, w, h)
        val gRight = split.addKey('g', 800f, 225f, w, h)
        split.addKey('h', 900f, 225f, w, h)
        // a tap on the left edge of the right-hand g: far from f (across the gap), h is its neighbour, g is what it typed
        split.putTap(0, 'g', gRight, -0.45f, 0f)
        assertTrue(split.penalty(0, 'f') > 20f, "split: ${split.penalty(0, 'f')}")
        assertTrue(split.penalty(0, 'h') < split.penalty(0, 'f'))
        assertEquals(0f, split.penalty(0, 'g'))
        // the same tap on the left-hand g: f is the next key
        split.putTap(0, 'g', gLeft, -0.45f, 0f)
        assertTrue(split.penalty(0, 'f') < 1f, "left half: ${split.penalty(0, 'f')}")
        assertTrue(split.penalty(0, 'h') > 20f)
        // the best copy of a letter is the one nearest the tap
        assertEquals(gRight, split.bestKey('g', 780f, 225f))
        assertEquals(gLeft, split.bestKey('g', 520f, 225f))
    }

    @Test
    fun aLearnedOffsetMovesWhereTheKeyIsExpected() {
        // taps that land low on every key: a tap on the lower edge of e is what this user does when meaning e
        val t = keys()
        val (ex, ey) = centre('e')
        t.putTap(0, 'e', t.bestKey('e', ex, ey), 0f, 0.45f)
        val before = t.penalty(0, 'd')
        for (s in 0 until t.keyCount) t.setLearned(s, 0f, 0.35f, 0.22f, 0.22f)
        assertTrue(t.usesLearned)
        val after = t.penalty(0, 'd')
        assertTrue(after > before, "learned low taps make d less likely for a low tap on e: $before -> $after")
        t.clearLearned()
        assertEquals(before, t.penalty(0, 'd'), 1e-4f)
    }

    @Test
    fun recordingAndJudgingAllocateNothingAndBackspaceForgets() {
        val t = keys().word(at('t'), at('h'), at('e', 0.4f))
        assertEquals(3, t.length)
        t.setLength(2)
        assertEquals(2, t.length)
        assertTrue(t.penalty(2, 'r').isNaN())
        assertNotNull(t.letterAt(1).takeIf { it == 'h' })
        // putting a letter further on leaves the letters in between without a tap
        t.putNoTap(4, 'x')
        assertEquals(5, t.length)
        assertTrue(t.penalty(3, 'a').isNaN())
    }

    @Test
    fun aTwoLetterSlipTheTapsShowIsCorrectedAndOneTheyDoNotShowIsNot() {
        val e = engine(dict("get" to 4.6f))
        // letters alone never correct a two-letter word
        assertNull(e.predict("od", null, 3, false).autoCorrect)
        // the d was tapped on its edge towards f: "of"
        val edge = keys().word(at('o'), at('d', 0.45f))
        assertEquals("of", e.predict("od", null, 3, false, edge, 0).autoCorrect?.text)
        // the d was tapped in its middle, or a quarter of a key towards f: the taps do not say f, so it stays
        val middle = keys().word(at('o'), at('d'))
        assertNull(e.predict("od", null, 3, false, middle, 0).autoCorrect)
        val quarter = keys().word(at('o'), at('d', 0.25f))
        assertNull(e.predict("od", null, 3, false, quarter, 0).autoCorrect)
        // off: as before
        val off = PredictionEngine(listOf(dict("get" to 4.6f)), null, qwerty, PredictionConfig(spatialSureCost = 0f))
        assertNull(off.predict("od", null, 3, false, edge, 0).autoCorrect)
    }

    @Test
    fun aLearnedWordIsJudgedByTheTapsAsADictionaryWordIs() {
        // "gwt": the w was tapped on its edge towards e (the dictionary's "get"), the t on its edge towards y (the learned "gwy")
        val user = UserDictionary(true) { 20000L }
        repeat(40) { user.learnTypedWord("gwy", knownInDictionary = false) }
        val d = dict("get" to 5.5f)
        val e = PredictionEngine(listOf(d), user, qwerty)
        val tap = keys().word(at('g'), at('w', 0.45f), at('t', 0.45f))
        val p = e.predict("gwt", null, 3, false, tap, 0)
        // both slips are shown by the taps alike, and the user's word is the more frequent one
        assertEquals("gwy", p.suggestions[0].text, p.suggestions.joinToString { "${it.text} ${it.score}" })
        val score = { w: String -> p.suggestions.first { it.text == w }.score }
        assertTrue(score("gwy") > score("get"))
    }

    @Test
    fun theSpatialCostIsBoundedAndTheTypedLetterIsFree() {
        val c = PredictionConfig().spatialCosts
        assertEquals(PredictionConfig().spatialMinCost, c.cost(0f))
        assertEquals(PredictionConfig().spatialMaxCost, c.cost(1000f))
        // with weight 1, a likelihood ratio counts as the same ratio of word frequencies
        val cfg = PredictionConfig()
        assertEquals(cfg.spatialWeight / (Math.log(10.0).toFloat() * cfg.costWeight), c.scale, 1e-6f)
    }

    private companion object {
        /** Words that are no candidate for anything typed here, so the dictionary is not tiny. */
        val FILLER = listOf("and", "of", "to", "in", "is", "it", "you", "that", "was", "for", "on", "are", "with", "as", "be")
            .map { WordEntry(it, 200) }
    }
}
