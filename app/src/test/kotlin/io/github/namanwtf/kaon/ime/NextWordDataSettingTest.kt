package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.KdicWriter
import io.github.namanwtf.kaon.prediction.WordEntry
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * "Next-word suggestions from the new language data" ([SuggestionProvider.onNextWordData]): off, the strip after a space and
 * the ranking of the suggestions while a word is typed are those of 0.1.16 in every language.
 *
 * The dictionaries of 0.1.16 had the same words, frequencies, flags and cased forms as the shipped ones; only English and
 * Hinglish had word pairs and sentence starters (checked byte for byte when the new tables were added: `tools/dicts/build_dicts.py`
 * changes only the pair section). [as0116] gives English as shipped, Hinglish exactly as in 0.1.16
 * ([PredictionTestSupport.hinglish0116], checked against its SHA-256) and the others written again without pairs, so a provider
 * on them answers as 0.1.16 did. Off, Hinglish reads its 0.1.16 pairs less [DROPPED] (`tools/dicts/older_pairs.py`).
 */
class NextWordDataSettingTest {
    /** The dictionaries of 0.1.16. */
    private val as0116 = object : DictionarySource {
        override fun has(language: String) = PredictionTestSupport.source.has(language)
        override fun openShorthand(): InputStream? = PredictionTestSupport.source.openShorthand()
        override fun open(language: String): InputStream {
            if (language == "hi-latn") return ByteArrayInputStream(PredictionTestSupport.hinglish0116)
            val bytes = PredictionTestSupport.source.open(language).use { it.readBytes() }
            if (language in KdicDictionaries.PAIRS_IN_0_1_15) return ByteArrayInputStream(bytes)
            val d = KdicDictionary.read(bytes)
            val words = ArrayList<WordEntry>(d.wordCount)
            val cased = HashMap<String, String>()
            d.forEachEntry { word, display, frequency, flags ->
                words += WordEntry(word, frequency, flags)
                if (display != word) cased[word] = display
            }
            return ByteArrayInputStream(KdicWriter.write(d.language, words, casedForms = cased))
        }
    }

    /** The pairs of 0.1.16 the setting off leaves out in Hinglish (violent, or one religion against a caste). */
    private val DROPPED = setOf(
        "aapki" to "lash", "goli" to "maar", "anusar" to "fansi", "unki" to "mrityu", "uski" to "mrityu",
        "bin" to "laden", "hindu" to "dalit",
    )

    /** Previous words (none: the start of a sentence) and what is typed, per layout. */
    private val cases: Map<String, Pair<List<List<String>>, List<String>>> = mapOf(
        "de_qwertz" to (listOf(emptyList<String>(), listOf("vielen"), listOf("ich"), listOf("und"), listOf("zwetschgenbaum")) to listOf("", "d", "ha", "ge", "Sch")),
        "fr_azerty" to (listOf(emptyList<String>(), listOf("je"), listOf("merci"), listOf("il"), listOf("de")) to listOf("", "p", "co", "ec")),
        "es_qwerty" to (listOf(emptyList<String>(), listOf("muchas"), listOf("yo"), listOf("de")) to listOf("", "g", "qu", "es")),
        "hi_inscript" to (listOf(emptyList<String>(), listOf("क्या"), listOf("के"), listOf("है")) to listOf("", "क", "है", "प्र")),
        "ru_jcuken" to (listOf(emptyList<String>(), listOf("я"), listOf("спасибо")) to listOf("", "п", "сп")),
        "hi_latn_qwerty" to (
            listOf(emptyList<String>(), listOf("kya"), listOf("main"), listOf("aap"), listOf("mujhe"), listOf("bahut"), listOf("hai")) to
                listOf("", "t", "ka", "h", "ba")
            ),
    )

    private fun answers(provider: KdicSuggestionProvider, layout: String, careful: Boolean): List<List<Candidate>> {
        val (previous, typed) = cases.getValue(layout)
        val out = ArrayList<List<Candidate>>()
        for (p in previous) for (t in typed) for (caps in listOf(true, false)) {
            out += provider.suggest(
                SuggestionRequest(t, p, layout, "en-US", 3, careful = careful, capitaliseSentenceStart = caps),
            )
        }
        return out
    }

    @Test
    fun offIsTheStripAndTheRankingOf0116InTheLanguagesWhosePairsChanged() {
        val then = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(as0116))
        val off = PredictionTestSupport.provider().also { it.onNextWordData(false) }
        val on = PredictionTestSupport.provider()
        for (layout in cases.keys) for (careful in listOf(false, true)) {
            val expected = answers(then, layout, careful)
            assertEquals(expected, answers(off, layout, careful), "$layout careful=$careful")
            // the setting does something there: on, the new pairs change some answers
            assertNotEquals(expected, answers(on, layout, careful), "$layout careful=$careful")
        }
    }

    @Test
    fun englishIsTheSameEitherWay() {
        val off = PredictionTestSupport.provider().also { it.onNextWordData(false) }
        val on = PredictionTestSupport.provider()
        val cases = mapOf(
            "en_qwerty" to listOf(emptyList(), listOf("thank"), listOf("i"), listOf("of"), listOf("zwxq")),
        )
        for ((layout, previous) in cases) for (p in previous) for (t in listOf("", "t", "ka", "h")) for (careful in listOf(false, true)) {
            val r = SuggestionRequest(t, p, layout, "en-US", 3, careful = careful)
            assertEquals(on.suggest(r), off.suggest(r), "$layout $p '$t' careful=$careful")
        }
    }

    @Test
    fun theSettingTakesEffectOnTheNextQuestionBothWays() {
        val provider = PredictionTestSupport.provider()
        val after = SuggestionRequest("", listOf("vielen"), "de_qwertz", "en-US", 3)
        assertTrue(provider.suggest(after).any { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
        provider.onNextWordData(false)
        val then = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(as0116))
        assertEquals(then.suggest(after), provider.suggest(after))
        assertTrue(provider.suggest(after).none { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
        provider.onNextWordData(true)
        assertTrue(provider.suggest(after).any { it.text.equals("dank", ignoreCase = true) }, provider.suggest(after).toString())
    }

    @Test
    fun withoutPairsKeepsEveryWordAndDropsOnlyThePairs() {
        val d = KdicDictionaries(PredictionTestSupport.source).get("de_qwertz")!!
        val w = d.withoutPairs()
        assertTrue(d.hasBigrams && !w.hasBigrams)
        assertEquals(emptyList(), w.followersOf("vielen"))
        assertEquals(emptyList(), w.sentenceStarters())
        assertEquals(d.wordCount, w.wordCount)
        for (word in listOf("dank", "haus", "der", "zwetschgenbaum", "berlin")) {
            assertEquals(d.contains(word), w.contains(word), word)
            assertEquals(d.frequency(word), w.frequency(word), word)
            assertEquals(d.flags(word), w.flags(word), word)
            assertEquals(d.displayForm(word), w.displayForm(word), word)
        }
        assertTrue(w.withoutPairs() === w)
    }
    @Test
    fun hinglishOffReadsEveryPairAndStarterOf0116ButTheDroppedOnes() {
        val dicts = KdicDictionaries(PredictionTestSupport.source)
        val shipped = dicts.get("hi_latn_qwerty")!!
        val off = dicts.forNextWordData(shipped, on = false)
        assertTrue(off !== shipped && dicts.olderPairsNow(shipped) === off)
        assertTrue(dicts.forNextWordData(shipped, on = true) === shipped)
        val then = KdicDictionary.read(PredictionTestSupport.hinglish0116)
        assertEquals(then.sentenceStarters(), off.sentenceStarters())
        assertEquals(then.wordCount, off.wordCount)
        val dropped = HashSet<Pair<String, String>>()
        var firsts = 0
        then.forEachEntry { word, display, frequency, flags ->
            assertEquals(frequency, off.frequency(word), word)
            assertEquals(flags, off.flags(word), word)
            assertEquals(display, off.displayForm(word), word)
            val was = then.followersOf(word)
            if (was.isNotEmpty()) firsts++
            val kept = was.filter { (word to it.word) !in DROPPED }
            assertEquals(kept, off.followersOf(word), word)
            for (f in was) if ((word to f.word) in DROPPED) dropped += word to f.word
        }
        assertEquals(DROPPED, dropped)
        assertTrue(firsts > 2000, "$firsts first words")
        // and on, the shipped pairs: the new data changed Hinglish's table
        assertNotEquals(then.followersOf("mera"), shipped.followersOf("mera"))
    }

    @Test
    fun thePairsOf0116FitOnlyTheirOwnWordList() {
        val dicts = KdicDictionaries(PredictionTestSupport.source)
        val file = java.io.File("src/main/assets/dicts/older/hi-latn.kdp").readBytes()
        assertTrue(file.size < 60_000, "${file.size} bytes")
        val hinglish = dicts.get("hi_latn_qwerty")!!
        hinglish.withPairsFrom(file) // fits
        // another language, or another word list, or a damaged file: refused
        val german = KdicDictionaries(PredictionTestSupport.source).get("de_qwertz")!!
        kotlin.test.assertFailsWith<io.github.namanwtf.kaon.prediction.KdicFormatException> { german.withPairsFrom(file) }
        val otherWords = KdicDictionary.read(
            KdicWriter.write("hi-latn", listOf(WordEntry("kya", 200, 0), WordEntry("hai", 200, 0))),
        )
        kotlin.test.assertFailsWith<io.github.namanwtf.kaon.prediction.KdicFormatException> { otherWords.withPairsFrom(file) }
        for (at in listOf(0, 20, file.size / 2, file.size - 1)) {
            val bad = file.copyOf().also { it[at] = (it[at].toInt() xor 0x41).toByte() }
            kotlin.test.assertFailsWith<io.github.namanwtf.kaon.prediction.KdicFormatException>("byte $at") { hinglish.withPairsFrom(bad) }
        }
        kotlin.test.assertFailsWith<io.github.namanwtf.kaon.prediction.KdicFormatException> { hinglish.withPairsFrom(file.copyOf(file.size - 3)) }
        // without the file (or with a damaged one) the setting off reads no pairs of Hinglish's dictionary, as a language without
        val noFile = KdicDictionaries(object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String) = PredictionTestSupport.source.open(language)
        })
        val h = noFile.get("hi_latn_qwerty")!!
        assertEquals(null, noFile.olderPairs(h))
        assertTrue(!noFile.forNextWordData(h, on = false).hasBigrams)
        // English and the other languages have no such file
        assertEquals(null, dicts.olderPairs(KdicDictionaries(PredictionTestSupport.source).get("en_qwerty")!!))
    }

    @Test
    fun aDamagedPairsFileIsReadOnceOnly() {
        val file = java.io.File("src/main/assets/dicts/older/hi-latn.kdp").readBytes()
        val bad = file.copyOf().also { it[file.size / 2] = (it[file.size / 2].toInt() xor 0x41).toByte() }
        var reads = 0
        val dicts = KdicDictionaries(object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String) = PredictionTestSupport.source.open(language)
            override fun openOlderPairs(language: String): java.io.InputStream { reads++; return bad.inputStream() }
        })
        val h = dicts.get("hi_latn_qwerty")!!
        repeat(5) {
            assertEquals(null, dicts.olderPairs(h))
            assertTrue(!dicts.forNextWordData(h, on = false).hasBigrams)
        }
        // a new dictionary object (the engine rebuilt, or the dictionary read again after release) does not read it again either
        dicts.release()
        val again = dicts.get("hi_latn_qwerty")!!
        assertEquals(null, dicts.olderPairs(again))
        assertEquals(1, reads)
        // a good file is read once and kept
        var goodReads = 0
        val good = KdicDictionaries(object : DictionarySource {
            override fun has(language: String) = PredictionTestSupport.source.has(language)
            override fun open(language: String) = PredictionTestSupport.source.open(language)
            override fun openOlderPairs(language: String): java.io.InputStream { goodReads++; return file.inputStream() }
        })
        val g = good.get("hi_latn_qwerty")!!
        repeat(3) { assertTrue(good.olderPairs(g)!!.hasBigrams) }
        assertEquals(1, goodReads)
    }

    /** A source of the shipped dictionaries whose 0.1.16 pairs file is read through [olderPairs], counted in [reads]. */
    private class CountingSource(val olderPairs: (Int) -> java.io.InputStream) : DictionarySource {
        @Volatile var reads = 0
        override fun has(language: String) = PredictionTestSupport.source.has(language)
        override fun open(language: String) = PredictionTestSupport.source.open(language)
        override fun openOlderPairs(language: String): java.io.InputStream = synchronized(this) { ++reads }.let(olderPairs)
    }

    private val pairsFile by lazy { java.io.File("src/main/assets/dicts/older/hi-latn.kdp").readBytes() }

    /** Short of memory while reading the pairs file is not taken for a damaged file: the next question reads it again. */
    @Test
    fun aPairsReadCutShortByLowMemoryIsTriedAgain() {
        val src = CountingSource { n -> if (n == 1) throw OutOfMemoryError("test") else pairsFile.inputStream() }
        val dicts = KdicDictionaries(src)
        val h = dicts.get("hi_latn_qwerty")!!
        assertEquals(null, dicts.olderPairs(h))
        assertTrue(dicts.olderPairs(h)!!.hasBigrams)
        assertEquals(2, src.reads)
    }

    /**
     * The copy with the 0.1.16 pairs is read once while its dictionary is held, main or "other" (en -> Hinglish -> en keeps
     * it), read once when two threads ask together, and let go once the dictionary is held nowhere.
     */
    @Test
    fun theOlderPairsAreReadOnceAndLetGoWithTheirDictionary() {
        val src = CountingSource { pairsFile.inputStream() }
        val dicts = KdicDictionaries(src)
        val h = dicts.get("hi_latn_qwerty")!!
        val view = dicts.olderPairs(h)!!
        dicts.get("en_qwerty") // Hinglish is parked as an "other" dictionary
        assertSame(h, dicts.peekOther("hi-latn"))
        assertSame(view, dicts.olderPairsNow(h))
        assertSame(h, dicts.get("hi_latn_qwerty"))
        assertSame(view, dicts.forNextWordData(h, on = false))
        assertEquals(1, src.reads)
        // as a partner of a mix, then dropped from it: the copy goes with it
        dicts.get("en_qwerty")
        dicts.getOthers("en", listOf("hi-latn"))
        assertSame(view, dicts.olderPairsNow(h))
        dicts.getOthers("en", emptyList())
        assertEquals(null, dicts.olderPairsNow(h))
        assertEquals(null, dicts.peekOther("hi-latn"))

        // two threads at keyboard start: one read
        val slow = CountingSource { Thread.sleep(150); pairsFile.inputStream() }
        val both = KdicDictionaries(slow)
        val d = both.get("hi_latn_qwerty")!!
        val start = java.util.concurrent.CountDownLatch(1)
        val got = java.util.concurrent.ConcurrentLinkedQueue<Any>()
        val threads = List(2) { Thread { start.await(); got += both.olderPairs(d) ?: "none" } }
        threads.forEach { it.start() }
        start.countDown()
        threads.forEach { it.join(5000) }
        assertEquals(1, slow.reads)
        assertEquals(1, got.toList().map { System.identityHashCode(it) }.distinct().size, "both get the same copy")
    }

    @Test
    fun hinglishFollowsTheSettingBothWaysOnTheNextQuestion() {
        val provider = PredictionTestSupport.provider()
        val then = PredictionTestSupport.provider(PredictionTestSupport.store(), KdicDictionaries(as0116))
        val now = PredictionTestSupport.provider()
        val asks = listOf(listOf("mera"), listOf("ye"), listOf("tum"), listOf("main"), listOf("kya"), emptyList()).map {
            SuggestionRequest("", it, "hi_latn_qwerty", "en-US", 3)
        }
        val shipped = asks.map { now.suggest(it) }
        val older = asks.map { then.suggest(it) }
        assertNotEquals(shipped, older)
        assertEquals(shipped, asks.map { provider.suggest(it) })
        provider.onNextWordData(false)
        assertEquals(older, asks.map { provider.suggest(it) })
        provider.onNextWordData(true)
        assertEquals(shipped, asks.map { provider.suggest(it) })
    }
    /**
     * "Type in several languages at once" on the English layout, whose own pairs the setting does not change: the other
     * languages of the mix (Hinglish, Spanish) still follow it, on the next question, both ways.
     */
    @Test
    fun theOtherLanguagesOfAMixFollowTheSettingBothWays() {
        val enabled = listOf("en_qwerty", "hi_latn_qwerty", "es_qwerty")
        fun mixed(dicts: KdicDictionaries) = PredictionTestSupport.provider(PredictionTestSupport.store(), dicts).also { it.onEnabledLanguages(enabled) }
        val provider = mixed(KdicDictionaries(PredictionTestSupport.source))
        val now = mixed(KdicDictionaries(PredictionTestSupport.source))
        val then = mixed(KdicDictionaries(as0116))
        val asks = listOf(listOf("muchas"), listOf("yo", "quiero"), listOf("tum", "kya"), listOf("mujhe", "lagta"), listOf("thank")).map {
            SuggestionRequest("", it, "en_qwerty", "en-US", 3, spatial = true, mixLanguages = true)
        }
        val shipped = asks.map { now.suggest(it) }
        val older = asks.map { then.suggest(it) }
        assertNotEquals(shipped, older)
        assertEquals(shipped, asks.map { provider.suggest(it) })
        provider.onNextWordData(false)
        assertEquals(older, asks.map { provider.suggest(it) })
        provider.onNextWordData(true)
        assertEquals(shipped, asks.map { provider.suggest(it) })
        for (p in listOf(provider, now, then)) p.release()
    }

    /**
     * The keyboard prepares a field's flick-up words before it reads the settings, so the setting can change while Hinglish's
     * engine is being built with the old value: the engine is built again with the new one, and the keys are not left empty
     * (an engine built for the other value is never used). Here the build is held while it reads the 0.1.16 pairs (setting
     * off) and the setting turns on meanwhile; the keyboard's own order (on while building, then off) takes the same path.
     */
    @Test
    fun theSettingChangedWhileTheFlickEngineIsBuiltIsTakenUp() {
        val store = PredictionTestSupport.store()
        val reading = java.util.concurrent.CountDownLatch(1)
        val gate = java.util.concurrent.CountDownLatch(1)
        val src = CountingSource { reading.countDown(); gate.await(); pairsFile.inputStream() }
        val held = KdicFlickPredictor(KdicDictionaries(src), store, io.github.namanwtf.kaon.gesture.NoFlickWords, loadOnCaller = false)
        held.setNextWordData(false)
        val shipped = KdicFlickPredictor(KdicDictionaries(PredictionTestSupport.source), store, io.github.namanwtf.kaon.gesture.NoFlickWords)
        val r = PredictionTestSupport.request("", previous = listOf("mera"), language = "hi_latn_qwerty")
        val expected = shipped.predict(r, emptyList())
        assertTrue(expected.isNotEmpty())
        held.prepare("hi_latn_qwerty")
        assertTrue(reading.await(20, java.util.concurrent.TimeUnit.SECONDS), "the build reads the 0.1.16 pairs")
        held.setNextWordData(true) // nothing built yet: the build under way has the old value
        gate.countDown()
        val until = System.nanoTime() + 20_000_000_000L
        var got = held.predict(r, emptyList())
        while (got != expected && System.nanoTime() < until) {
            Thread.sleep(20)
            got = held.predict(r, emptyList())
        }
        assertEquals(expected, got)
        held.release()
    }

    /**
     * The same while the engine built is another language's, of the field before (English): the setting changed while the
     * next field's Hinglish engine is being built rebuilds Hinglish's, not English's.
     */
    @Test
    fun theSettingChangedWhileTheNextLanguagesFlickEngineIsBuiltIsTakenUp() {
        val store = PredictionTestSupport.store()
        val reading = java.util.concurrent.CountDownLatch(1)
        val gate = java.util.concurrent.CountDownLatch(1)
        val src = CountingSource { reading.countDown(); gate.await(); pairsFile.inputStream() }
        val held = KdicFlickPredictor(KdicDictionaries(src), store, io.github.namanwtf.kaon.gesture.NoFlickWords, loadOnCaller = false)
        held.setNextWordData(false)
        fun waitFor(r: SuggestionRequest, until: (List<io.github.namanwtf.kaon.gesture.FlickWord>) -> Boolean): List<io.github.namanwtf.kaon.gesture.FlickWord> {
            val end = System.nanoTime() + 20_000_000_000L
            var got = held.predict(r, emptyList())
            while (!until(got) && System.nanoTime() < end) {
                Thread.sleep(20)
                got = held.predict(r, emptyList())
            }
            return got
        }
        val en = PredictionTestSupport.request("", previous = listOf("thank"), language = "en_qwerty")
        held.prepare("en_qwerty")
        assertTrue(waitFor(en) { it.isNotEmpty() }.isNotEmpty(), "English built first")
        val shipped = KdicFlickPredictor(KdicDictionaries(PredictionTestSupport.source), store, io.github.namanwtf.kaon.gesture.NoFlickWords)
        val r = PredictionTestSupport.request("", previous = listOf("mera"), language = "hi_latn_qwerty")
        val expected = shipped.predict(r, emptyList())
        assertTrue(expected.isNotEmpty())
        held.prepare("hi_latn_qwerty")
        assertTrue(reading.await(20, java.util.concurrent.TimeUnit.SECONDS), "the build reads the 0.1.16 pairs")
        held.setNextWordData(true) // English is the engine built; Hinglish's is under way with the old value
        gate.countDown()
        assertEquals(expected, waitFor(r) { it == expected })
        held.release()
    }

    /** Flick up and the swipe context read the same pairs as the strip: off, Hinglish's of 0.1.16. */
    @Test
    fun hinglishFlickKeysAndSwipeContextOffAreThoseOf0116() {
        val store = PredictionTestSupport.store()
        val shippedDicts = KdicDictionaries(PredictionTestSupport.source)
        val thenDicts = KdicDictionaries(as0116)
        val off = KdicFlickPredictor(shippedDicts, store, io.github.namanwtf.kaon.gesture.NoFlickWords).also { it.setNextWordData(false) }
        val then = KdicFlickPredictor(thenDicts, store, io.github.namanwtf.kaon.gesture.NoFlickWords)
        val on = KdicFlickPredictor(KdicDictionaries(PredictionTestSupport.source), store, io.github.namanwtf.kaon.gesture.NoFlickWords)
        var differs = false
        for (previous in listOf(listOf("mera"), listOf("ye"), listOf("tum"), listOf("main"), listOf("kya"), emptyList())) {
            for (typed in listOf("", "k", "ha")) {
                val r = PredictionTestSupport.request(typed, previous = previous, language = "hi_latn_qwerty")
                val expected = then.predict(r, emptyList())
                assertEquals(expected, off.predict(r, emptyList()), "$previous '$typed'")
                if (on.predict(r, emptyList()) != expected) differs = true
            }
        }
        assertTrue(differs, "on, the shipped pairs")
        // swipe: the context after "mera" is built from the 0.1.16 followers once the keyboard has read them
        val swipeDicts = KdicDictionaries(PredictionTestSupport.source)
        val d = swipeDicts.get("hi_latn_qwerty")!!
        val swipeOff = io.github.namanwtf.kaon.ime.swipe.SwipeContextSource(swipeDicts, null, nextWordData = { false })
        assertEquals(null, swipeOff.priorFor("hi_latn_qwerty", "mera"), "the 0.1.16 pairs are not read on the main thread")
        swipeDicts.forNextWordData(d, on = false)
        val prior = swipeOff.priorFor("hi_latn_qwerty", "mera") as io.github.namanwtf.kaon.swipe.SwipeContextPrior
        val older = KdicDictionary.read(PredictionTestSupport.hinglish0116).followersOf("mera").map { it.word }.toSet()
        val newer = d.followersOf("mera").map { it.word }.toSet()
        for (w in newer - older) assertEquals(0.0, prior.probability(w), w)
        for (w in older) assertTrue(prior.probability(w) > 0.0, w)
        val swipeOn = io.github.namanwtf.kaon.ime.swipe.SwipeContextSource(swipeDicts, null, nextWordData = { true })
        val priorOn = swipeOn.priorFor("hi_latn_qwerty", "mera") as io.github.namanwtf.kaon.swipe.SwipeContextPrior
        for (w in newer) assertTrue(priorOn.probability(w) > 0.0, w)
    }
}
