package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * "Catch slips when typing quickly" ([PredictionEngine.predict] with strong = true, [StrongCorrection]): it only adds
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

    private fun auto(
        e: PredictionEngine, typed: String, taps: TouchEvidence?, strong: Boolean, previous: String? = null, start: Boolean = false,
        space: Boolean = strong,
    ) = e.predict(typed, previous, 3, start, taps, 0, strong = strong, strongSpace = space).autoCorrect?.text

    private val common = listOf(
        "the" to 7.7f, "of" to 7.4f, "and" to 7.4f, "to" to 7.4f, "in" to 7.3f, "is" to 7.0f, "it" to 7.0f, "for" to 7.0f,
        "you" to 7.0f, "on" to 6.8f, "be" to 6.8f, "at" to 6.7f, "or" to 6.6f, "by" to 6.6f, "as" to 6.8f, "we" to 6.7f,
        "data" to 5.2f, "set" to 5.4f, "best" to 5.8f, "way" to 6.0f, "german" to 5.0f, "germany" to 5.2f, "unity" to 4.0f,
    )

    @Test
    fun aRareLongWordWhoseSlipTheTapsShowIsFixed() {
        // "malignant" is rarer than 0.1.33 corrects into (Zipf 3.8); the u was tapped towards i, not as near as 0.1.33's "spatially sure" rule asks
        val d = dict(common + listOf("a" to 7.4f, "malignant" to 3.5f, "benign" to 3.5f, "tumour" to 4.0f), mapOf("a" to listOf("malignant" to 0.001)))
        val e = engine(d)
        val t = taps("malugnant", mapOf(3 to (0.35f to 0f)))
        assertNull(auto(e, "malugnant", t, strong = false, previous = "a"))
        assertEquals("malignant", auto(e, "malugnant", t, strong = true, previous = "a"))
        // only into a word that the dictionary's word pairs know after the word before it, never at the start of a text
        assertNull(auto(e, "malugnant", t, strong = true, previous = "tumour"))
        assertNull(auto(e, "malugnant", t, strong = true, start = true))
        // the same letters tapped in the middle of their keys: the taps do not show a slip, nothing changes
        assertNull(auto(e, "malugnant", taps("malugnant"), strong = true, previous = "a"))
        // and without taps (a hardware keyboard, a pasted word): nothing changes either
        assertNull(auto(e, "malugnant", null, strong = true, previous = "a"))
    }

    @Test
    fun aTwoLetterWordThatIsNoWordIsLeftAsIn0133() {
        // Hinglish "ke" typed with only English, the k tapped low towards the m ("alert ke kiye"), and "js" tapped towards
        // the i: "me" and "is" are known pairs after the word before, but a two-letter word that is no word is often a word of
        // another language, so only the rules of 0.1.33 decide
        val e = engine(dict(common + listOf("alert" to 4.5f, "me" to 7.0f), mapOf("alert" to listOf("me" to 0.01), "it" to listOf("is" to 0.1))))
        for (dy in listOf(0.25f, 0.3f, 0.35f, 0.4f, 0.45f)) {
            val ke = taps("ke", mapOf(0 to (0.1f to dy)))
            assertEquals(auto(e, "ke", ke, strong = false, previous = "alert"), auto(e, "ke", ke, strong = true, previous = "alert"), "ke $dy")
            val js = taps("js", mapOf(0 to (0.15f to -dy)))
            assertEquals(auto(e, "js", js, strong = false, previous = "it"), auto(e, "js", js, strong = true, previous = "it"), "js $dy")
        }
    }

    @Test
    fun aCapitalisedWordInsideASentenceIsLeftAsIn0133() {
        // a capital inside a sentence is a name, mostly ("Gita", "Dara", "Uma"): never corrected, as in 0.1.33
        val e = engine(dict(common + listOf("vita" to 4.0f, "una" to 4.0f, "niche" to 4.0f, "have" to 6.8f)))
        for ((typed, wrong) in listOf("Gwrman" to 1, "Gita" to 0, "Dara" to 2, "Uma" to 1, "Noche" to 1, "Hace" to 2)) {
            val t = taps(typed, mapOf(wrong to (0.45f to 0f)))
            assertNull(auto(e, typed, t, strong = true, previous = "met"), typed)
            assertNull(auto(e, typed, t, strong = false, previous = "met"), typed)
            // at the start of a sentence too, no slip correction is added to what 0.1.33 does ("Kaja" is no "Naja")
            assertEquals(auto(e, typed, t, strong = false, start = true), auto(e, typed, t, strong = true, start = true), typed)
        }
    }

    @Test
    fun aOneLetterWordIsLeftAsIn0133() {
        val e = engine(dict(common + listOf("i" to 7.1f, "a" to 7.4f)))
        // "O negative", "the letter s", "press q", "J. S. Bach": each letter tapped on the edge next to "i" or "a"
        for ((typed, start, previous) in listOf(Triple("O", true, null), Triple("O", false, "type"), Triple("s", false, "letter"), Triple("q", false, "press"), Triple("S", false, "J."))) {
            val t = taps(typed, mapOf(0 to (-0.45f to 0f)))
            assertNull(auto(e, typed, t, strong = true, previous = previous, start = start), typed)
        }
    }

    @Test
    fun aRareRealWordAfterAWordItGoesWithStays() {
        // "friend or foe", "and foe", "the tor browser": the e tapped towards the r, the t towards the f
        val d = dict(
            common + listOf("foe" to 3.6f, "tor" to 3.5f, "browser" to 4.5f, "friend" to 5.5f, "looking" to 5.5f, "most" to 6.0f),
            mapOf("or" to listOf("foe" to 0.001), "looking" to listOf("for" to 0.2), "most" to listOf("of" to 0.3)),
        )
        val e = engine(d)
        val foe = taps("foe", mapOf(2 to (0.4f to 0f)))
        // the dictionary knows "or foe": the typed word goes with the word before it
        assertNull(auto(e, "foe", foe, strong = false, previous = "or"), "off")
        assertNull(auto(e, "foe", foe, strong = true, previous = "or"))
        // nor does it know "and for" or "the for": a word of three letters or more becomes only a correction that goes there
        assertNull(auto(e, "foe", foe, strong = true, previous = "and"))
        assertNull(auto(e, "tor", taps("tor", mapOf(0 to (-0.4f to 0.4f))), strong = true, previous = "the"))
        assertNull(auto(e, "foe", foe, strong = true), "no word before it")
        // after a word the correction goes with, the same taps are a slip
        assertEquals("for", auto(e, "foe", foe, strong = true, previous = "looking"))
        // a two-letter word too: "og" with the g tapped towards the f, after "most"
        val og = engine(dict(common + listOf("og" to 3.6f, "most" to 6.0f), mapOf("most" to listOf("of" to 0.3))))
        assertEquals("of", auto(og, "og", taps("og", mapOf(1 to (-0.4f to 0f))), strong = true, previous = "most"))
        assertNull(auto(og, "og", taps("og"), strong = true, previous = "most"), "a g tapped in its middle stays")
        assertNull(auto(og, "og", taps("og", mapOf(1 to (-0.4f to 0f))), strong = true, start = true), "no word before it")
    }

    @Test
    fun aRareWordIsNeverTheCorrection() {
        // "use npm" -> "jpn", "bpm", "nom"; "the dojo" -> "soho": words below StrongCorrection.slipMinZipf are no correction
        val d = dict(common + listOf("jpn" to 2.6f, "bpm" to 2.9f, "nom" to 2.8f, "soho" to 3.0f, "use" to 6.5f))
        val e = engine(d)
        assertNull(auto(e, "npm", taps("npm", mapOf(0 to (0.4f to 0f))), strong = true, previous = "use"))
        assertNull(auto(e, "npm", taps("npm", mapOf(2 to (-0.4f to 0f))), strong = true, previous = "use"))
        assertNull(auto(e, "dojo", taps("dojo", mapOf(0 to (-0.4f to 0f), 2 to (-0.4f to 0f))), strong = true, previous = "the"))
    }

    @Test
    fun aMissedSpaceBetweenFrequentWordsIsPutBack() {
        val pairs = mapOf("think" to listOf("of" to 0.1), "of" to listOf("the" to 0.25), "the" to listOf("data" to 0.01, "german" to 0.001), "data" to listOf("set" to 0.02), "german" to listOf("unity" to 0.01))
        val e = engine(dict(common + listOf("think" to 6.0f), pairs))
        assertNull(auto(e, "ofthe", taps("ofthe"), strong = false, previous = "think"))
        assertEquals("of the", auto(e, "ofthe", taps("ofthe"), strong = true, previous = "think"))
        // only where the caller allows it (the languages of StrongCorrection.SPACE_LANGUAGES, and no other enabled)
        assertNull(auto(e, "ofthe", taps("ofthe"), strong = true, previous = "think", space = false))
        // never at the start of a text: there is no word before for the first word to go with
        assertNull(auto(e, "Ofthe", taps("Ofthe"), strong = true, start = true))
        // only from taps: not for a hardware keyboard or a word reopened after a cursor move
        assertNull(auto(e, "ofthe", null, strong = true, previous = "think"))
        // an unknown compound of two ordinary words stays as typed
        assertNull(auto(e, "dataset", taps("dataset"), strong = true, previous = "the"))
        // the space tapped high on the bottom row: the b was tapped low, towards the space bar
        val t = taps("germanbunity", mapOf(6 to (0f to 0.4f)))
        assertEquals("german unity", auto(e, "germanbunity", t, strong = true, previous = "the"))
        assertNull(auto(e, "germanbunity", taps("germanbunity"), strong = true, previous = "the"), "a b tapped in its middle is a letter")
    }

    @Test
    fun aSplitMustGoWithTheWordBefore() {
        // "disfrutaron muchas" typed with only English enabled: "much as" is a pair, but "disfrutaron much" is none
        val d = dict(common + listOf("much" to 6.0f, "think" to 6.0f), mapOf("much" to listOf("as" to 0.05), "think" to listOf("of" to 0.1), "of" to listOf("the" to 0.25)))
        val e = engine(d)
        assertNull(auto(e, "muchas", taps("muchas"), strong = true, previous = "disfrutaron"))
        assertNull(auto(e, "muchas", taps("muchas"), strong = true, start = true), "nor at the start of a text (\"Muchas de\")")
        assertEquals("of the", auto(e, "ofthe", taps("ofthe"), strong = true, previous = "think"))
        assertNull(auto(e, "ofthe", taps("ofthe"), strong = true, previous = "disfrutaron"))
    }

    @Test
    fun noWordIsSplitInALanguageOutsideTheList() {
        // German ("nachkommendes" -> "nachkommen des"), Hindi in Latin letters ("hogaya" -> "ho gaya"), Slovenian ("zatone")
        for ((lang, words, typed) in listOf(
            Triple("de", listOf("nachkommen" to 4.0f, "des" to 7.0f), "nachkommendes"),
            Triple("hi-latn", listOf("ho" to 6.5f, "gaya" to 6.2f), "hogaya"),
            Triple("sl", listOf("zato" to 6.0f, "ne" to 7.0f), "zatone"),
        )) {
            val d = KdicDictionary.read(KdicWriter.write(lang, words.map { WordEntry(it.first, Math.round(it.second * 32)) }))
            val e = PredictionEngine(listOf(d), null, qwerty, PredictionConfig(slipGuards = false, honourReverted = false))
            assertNull(auto(e, typed, taps(typed), strong = true, space = true), typed)
        }
    }

    @Test
    fun aHabitOfTappingLowIsNoSpace() {
        // every key tapped a third of a key low (a thumb), the b a little lower still: without the habit learned the b is a
        // space tapped high; with it learned ("Learn how you type"), the b is low only by habit and stays a letter
        val d = dict(common, mapOf("the" to listOf("german" to 0.001), "german" to listOf("unity" to 0.01)))
        val e = engine(d)
        val typed = "germanbunity"
        fun low(learned: Boolean): TapPositions {
            val t = keys()
            if (learned) for (k in 0 until 26) t.setLearned(k, 0f, 0.3f, 0.4f, 0.4f)
            for ((i, c) in typed.withIndex()) {
                val (cx, cy) = centre(c)
                t.putTap(i, c, t.bestKey(c, cx, cy), 0f, 0.3f + (if (i == 6) 0.1f else 0f))
            }
            return t
        }
        assertEquals("german unity", auto(e, typed, low(learned = false), strong = true, previous = "the"))
        assertNull(auto(e, typed, low(learned = true), strong = true, previous = "the"))
    }

    @Test
    fun aWordOfAnyEnabledLanguageOrALearnedWordIsNeverTouched() {
        val d = dict(common + listOf("a" to 7.4f, "malignant" to 3.5f), mapOf("a" to listOf("malignant" to 0.001)))
        val other = KdicDictionary.read(KdicWriter.write("de", listOf(WordEntry("malugnant", 64))))
        val e = PredictionEngine(listOf(d), null, qwerty, PredictionConfig(slipGuards = false), otherLanguages = listOf(other))
        assertNull(auto(e, "malugnant", taps("malugnant", mapOf(3 to (0.35f to 0f))), strong = true, previous = "a"))
        val user = UserDictionary(true) { 20000L }
        repeat(3) { user.learnTypedWord("malugnant", knownInDictionary = false) }
        val withUser = PredictionEngine(listOf(d), user, qwerty, PredictionConfig(slipGuards = false))
        assertNull(auto(withUser, "malugnant", taps("malugnant", mapOf(3 to (0.35f to 0f))), strong = true, previous = "a"))
    }
}
