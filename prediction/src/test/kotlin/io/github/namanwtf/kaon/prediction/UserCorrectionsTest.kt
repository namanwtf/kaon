package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user's own corrections in [UserDictionary] ("Learn from your corrections"): counted, kept, ranked, undone, stored. */
class UserCorrectionsTest {
    private var day = 20_000L
    private fun dict(config: UserDictionary.Config = UserDictionary.Config()) = UserDictionary(config = config, clock = { day })

    @Test
    fun aPairIsKeptTheSecondTimeAndSeenOnceStaysInMemoryOnly() {
        val u = dict()
        assertFalse(u.learnCorrection("teh", "the"))
        assertNull(u.correctionFor("teh"))
        assertFalse(String(u.serialize()).contains("teh"), "seen once: never written")
        assertTrue(u.learnCorrection("Teh", "The"), "any case")
        assertEquals("the", u.correctionFor("teh"))
        assertEquals("the", u.correctionFor("TEH"))
        assertEquals(listOf("teh" to "the"), u.correctionPairs())
    }

    @Test
    fun onlyWordsOfLettersAndApostrophes() {
        val u = dict()
        for ((a, b) in listOf("t3h" to "the", "teh" to "th3", "naman@gmial" to "naman@gmail", "a" to "an", "teh" to "teh", "'teh" to "the", "teh'" to "the", "re-do" to "redo")) {
            repeat(3) { u.learnCorrection(a, b) }
        }
        assertEquals(emptyList(), u.correctionPairs())
        repeat(2) { u.learnCorrection("dont", "don’t") }
        assertEquals(listOf("dont" to "don't"), u.correctionPairs(), "the curly apostrophe is the straight one")
    }

    @Test
    fun nothingIsLearnedWhileLearningIsOff() {
        val u = dict()
        u.learningEnabled = false
        repeat(3) { u.learnCorrection("teh", "the") }
        assertEquals(0, u.correctionCount)
    }

    @Test
    fun undoneTwiceAPairIsForgottenAndRememberedAsUndone() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        assertFalse(u.rejectCorrection("teh", "the"), "one undo keeps it")
        assertEquals("the", u.correctionFor("teh"))
        assertTrue(u.rejectCorrection("teh", "the"), "the second forgets it")
        assertNull(u.correctionFor("teh"))
        assertTrue(u.isReverted("teh", "the"))
        // fixed by hand again twice: the user's again
        repeat(2) { u.learnCorrection("teh", "the") }
        assertEquals("the", u.correctionFor("teh"))
        assertFalse(u.isReverted("teh", "the"))
    }

    @Test
    fun aFixBetweenTwoUndosStartsTheCountAgain() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        u.rejectCorrection("teh", "the")
        u.learnCorrection("teh", "the")
        assertFalse(u.rejectCorrection("teh", "the"))
        assertEquals("the", u.correctionFor("teh"))
    }

    @Test
    fun theStrongerPairWinsAndPairsDecayLikeLearnedWords() {
        val u = dict()
        repeat(2) { u.learnCorrection("form", "from") }
        repeat(4) { u.learnCorrection("form", "forum") }
        assertEquals("forum", u.correctionFor("form"))
        day += 2_000 // many half-lives without use
        u.serialize()
        assertEquals(0, u.correctionCount, "decayed below the floor: forgotten")
    }

    @Test
    fun atMostTheConfiguredNumberOfPairsTheWeakestAndOldestGo() {
        val u = dict(UserDictionary.Config(maxCorrections = 3))
        val words = listOf("aa", "bb", "cc", "dd", "ee")
        for ((i, w) in words.withIndex()) {
            day += 1
            repeat(2 + (if (w == "aa") 3 else 0)) { u.learnCorrection(w + "x", w + "y") }
            assertTrue(u.correctionCount <= 3, "after $i")
        }
        assertEquals("aay", u.correctionFor("aax"), "the most used stays")
        assertEquals("eey", u.correctionFor("eex"), "the newest stays")
        assertNull(u.correctionFor("bbx"), "the weakest oldest goes")
    }

    @Test
    fun forgettingAPairAWordOrEverything() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        repeat(2) { u.learnCorrection("adn", "and") }
        repeat(2) { u.learnCorrection("nad", "and") }
        assertTrue(u.forgetCorrection("teh", "the"))
        assertNull(u.correctionFor("teh"))
        assertTrue(u.forgetCorrectionsTo("and"), "holding the corrected word")
        assertEquals(0, u.correctionCount)
        repeat(2) { u.learnCorrection("teh", "the") }
        u.clear()
        assertEquals(0, u.correctionCount)
    }

    @Test
    fun thePairsAreWrittenAsTheirOwnLineTypeAndReadBack() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        repeat(3) { u.learnCorrection("becuase", "because") }
        u.rejectCorrection("becuase", "because")
        u.learnTypedWord("zorblax", false); u.learnTypedWord("zorblax", false)
        val bytes = u.serialize()
        val text = String(bytes)
        assertTrue(text.lines().any { it.startsWith("C\tteh\tthe\t") }, text)
        val v = UserDictionary.deserialize(bytes, clock = { day })
        assertEquals(u.correctionPairs(), v.correctionPairs())
        assertEquals("the", v.correctionFor("teh"))
        assertTrue(v.rejectCorrection("becuase", "because"), "the undo already counted is kept: the next one forgets it")
        assertEquals(listOf("zorblax"), v.learnedWords())
    }

    @Test
    fun aReaderThatDoesNotKnowALineTypeSkipsItAndKeepsTheRest() {
        // 0.1.10 reads a file line by line and acts only on the types it knows (W, B, R, N), as this reader does with "Q":
        // a file with C lines is read by it as if they were not there
        val text = "KAON-USERDICT 1\nW\tgood\tgood\t3.0\t$day\t0\t0\t3\nC\tteh\tthe\t2.000\t$day\t0\nQ\tteh\tthe\nW\tfine\tfine\t2.0\t$day\t0\t0\t2\n"
        val u = UserDictionary.deserialize(text.toByteArray(), clock = { day })
        assertEquals(listOf("fine", "good"), u.learnedWords())
        assertEquals("the", u.correctionFor("teh"))
    }

    @Test
    fun damagedOrHostileCorrectionLinesAreSkipped() {
        val text = "KAON-USERDICT 1\nC\tteh\nC\tt3h\tthe\t2\t$day\t0\nC\tteh\tteh\t2\t$day\t0\nC\tteh\tthe\tNaN\t$day\t0\nC\tTEH\tthe\t2\t$day\t0\nC\tadn\tand\t2\t$day\t9\n"
        val u = UserDictionary.deserialize(text.toByteArray(), clock = { day })
        assertEquals(listOf("adn" to "and"), u.correctionPairs())
        assertTrue(u.rejectCorrection("adn", "and"), "an out-of-range undo count is read as one short of forgetting")
    }

    @Test
    fun aSlipLearnedOnlyFromTypingIsUnlearnedButAWordUsedOnPurposeStays() {
        val u = dict()
        repeat(2) { u.learnTypedWord("priay", false) }
        assertTrue(u.isLearnedWord("priay"))
        assertTrue(u.unlearnSlip("priay"))
        assertFalse(u.isLearnedWord("priay"))
        // a learned name is never forgotten as a slip, also when only this dictionary's data can tell (a file read late)
        repeat(2) { u.learnTypedWord("Rina", false) }
        assertFalse(u.unlearnSlip("Rina"))
        assertTrue(u.isLearnedName("rina"))
        repeat(UserDictionary.CONFIRMED_USES + 1) { u.learnTypedWord("kaon", false) }
        assertFalse(u.unlearnSlip("kaon"), "typed many times: the user means it")
        u.learnPick("zorblax", false)
        assertFalse(u.unlearnSlip("zorblax"), "picked: the user means it")
        u.learnTypedWord("teh", false)
        assertTrue(u.unlearnSlip("teh"), "a sighting not learned yet is dropped too")
    }

    // ---- the review of the first version ----

    @Test
    fun aPairAndItsReverseNeverBothStand() {
        val u = dict()
        repeat(2) { u.learnCorrection("peddle", "pedal") }
        assertEquals("pedal", u.correctionFor("peddle"))
        repeat(2) { u.learnCorrection("pedal", "peddle") }
        assertNull(u.correctionFor("peddle"), "the newer reverse pair replaces the older one: no loop")
        assertEquals("peddle", u.correctionFor("pedal"))
        assertEquals(listOf("pedal" to "peddle"), u.correctionPairs())
        u.learnCorrection("ot", "to")
        u.learnCorrection("to", "ot")
        u.learnCorrection("ot", "to")
        assertEquals("to", u.correctionFor("ot"), "kept: the fix back seen once is dropped then, not before")
        u.learnCorrection("to", "ot")
        assertEquals("to", u.correctionFor("ot"), "the fix back seen once after it is dropped")
    }

    @Test
    fun aFixBackSeenOnceLeavesThePairStanding() {
        val u = dict()
        repeat(2) { u.learnCorrection("peddle", "pedal") }
        u.learnCorrection("pedal", "peddle")
        assertEquals("pedal", u.correctionFor("peddle"), "one fix back is not yet what the user means: the pair stands")
        u.learnCorrection("pedal", "peddle")
        assertEquals(listOf("pedal" to "peddle"), u.correctionPairs(), "the fix back kept: then the pair goes")
    }

    @Test
    fun aFileOrBackupNeverBringsAPairAndItsReverse() {
        val header = String(dict().serialize()).lines().first()
        val both = "$header\nC\tpeddle\tpedal\t3.000\t$day\t0\nC\tpedal\tpeddle\t2.000\t$day\t0\n"
        val u = dict()
        u.load(both.toByteArray())
        assertEquals(listOf("peddle" to "pedal"), u.correctionPairs(), "read: the stronger stays")
        val v = dict()
        repeat(2) { v.learnCorrection("pedal", "peddle") }
        v.load("$header\nC\tpeddle\tpedal\t5.000\t$day\t0\n".toByteArray(), merge = true)
        assertEquals(listOf("peddle" to "pedal"), v.correctionPairs(), "merged (a backup, a file read late): the stronger stays")
        val w = dict()
        repeat(5) { w.learnCorrection("pedal", "peddle") }
        w.load("$header\nC\tpeddle\tpedal\t2.000\t$day\t0\n".toByteArray(), merge = true)
        assertEquals(listOf("pedal" to "peddle"), w.correctionPairs(), "merged: the stronger one here stays")
    }

    @Test
    fun aRetractedSightingTakesBackOnlyWhatItAdded() {
        fun line(u: UserDictionary, w: String) = String(u.serialize()).lines().first { it.startsWith("W\t$w\t") }.split('\t')
        val u = dict()
        // typed only at the start of sentences: the capital the keyboard gave counts no use and no vote ("Yaar", "Accha")
        repeat(6) { u.learnTypedWord("Zorbly", false, atSentenceStart = true) }
        assertEquals("0", line(u, "zorbly")[7], "no use counted at a sentence start")
        assertTrue(u.retractSighting("Zorbly", name = false))
        assertTrue(u.isLearnedWord("zorbly"), "typed six times, rewritten once: a word of the user's")
        // a capital in the middle of a sentence is a vote for it: taken back with the sighting
        repeat(3) { u.learnTypedWord("quibbel", false) }
        u.learnTypedWord("Quibbel", false)
        assertEquals(listOf("quibbel", "1", "3"), line(u, "quibbel").let { listOf(it[2], it[6], it[7]) })
        assertTrue(u.retractSighting("Quibbel", name = false))
        assertEquals(listOf("quibbel", "0", "2"), line(u, "quibbel").let { listOf(it[2], it[6], it[7]) }, "spelling, vote and use back")
        // a capital that made the spelling: the spelling before comes back too
        val v = dict()
        repeat(2) { v.learnTypedWord("Kiwo", false) }
        v.learnTypedWord("kiwo", false)
        v.learnTypedWord("Kiwo", false)
        assertEquals("Kiwo", line(v, "kiwo")[2])
        v.retractSighting("Kiwo", name = false)
        assertEquals(listOf("kiwo", "1", "2"), line(v, "kiwo").let { listOf(it[2], it[6], it[7]) })
    }

    @Test
    fun theNumberOfPairsIsReadWithoutWaitingForTheLock() {
        val u = dict()
        repeat(2) { u.learnCorrection("teh", "the") }
        val held = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        // a file being loaded holds the dictionary's lock for a while
        val loader = Thread { synchronized(u) { held.countDown(); release.await() } }
        loader.start()
        held.await()
        val read = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val count = read.submit<Int> { u.correctionCount }
            assertEquals(1, count.get(2, java.util.concurrent.TimeUnit.SECONDS), "the keyboard thread asks on every keystroke")
        } finally {
            release.countDown()
            loader.join()
            read.shutdownNow()
        }
    }

    @Test
    fun aPairTaughtInThisLanguageIsMadeAlsoWhenTheWordIsOneOfAnotherEnabledLanguage() {
        val es = TestDicts.load("es")
        assertTrue(es.contains("nad") && !TestDicts.load("en").contains("nad"))
        val u = UserDictionary(clock = { day })
        repeat(2) { u.learnCorrection("nad", "and") }
        val engine = PredictionEngine(listOf(TestDicts.load("en")), u, TestDicts.qwerty, PredictionConfig(), otherLanguages = listOf(es))
        val p = engine.withHabits(engine.predict("nad", "me", 3), null, ownCorrections = true, visible = 2)
        assertEquals("and", p.autoCorrect?.text, "an English pair, with Spanish on too")
    }

    @Test
    fun aPairInUseIsRenewedAndDoesNotDecayAway() {
        val u = dict()
        repeat(2) { u.learnCorrection("seperate", "separate") }
        repeat(8) {
            day += 50
            assertTrue(u.usedCorrection("seperate", "separate"), "made by the keyboard and kept")
        }
        assertEquals("separate", u.correctionFor("seperate"), "used for 400 days, never fixed by hand again")
        val unused = dict()
        repeat(2) { unused.learnCorrection("seperate", "separate") }
        day += 400
        assertNull(unused.correctionFor("seperate"), "a pair nobody uses still decays away")
        assertFalse(unused.usedCorrection("teh", "the"), "not a pair of the user's: nothing to renew")
    }

    @Test
    fun aUseKeepsTheUndoCount() {
        val u = dict()
        repeat(2) { u.learnCorrection("seperate", "separate") }
        assertFalse(u.rejectCorrection("seperate", "separate"))
        u.usedCorrection("seperate", "separate")
        assertTrue(u.rejectCorrection("seperate", "separate"), "two undos forget it, a use in between or not")
    }

    @Test
    fun aFixIsCountedOnItsOwnAndKeptOnlyWhenAskedTo() {
        val u = dict()
        assertEquals(1, u.noteFix("seperate", "separate"))
        assertEquals(2, u.noteFix("seperate", "separate"))
        assertEquals(emptyList(), u.correctionPairs(), "counted, not kept")
        assertTrue(u.learnCorrection("seperate", "separate", noted = true), "seen twice already: kept, not counted again")
        assertEquals(listOf("seperate" to "separate"), u.correctionPairs())
        assertFalse(u.learnCorrection("teh", "the", noted = true), "never counted: nothing to keep")
    }

    @Test
    fun turningLearningOffDropsTheFixesSeenOnce() {
        val u = dict()
        u.learnCorrection("seperate", "separate")
        u.learningEnabled = false
        u.learningEnabled = true
        assertFalse(u.learnCorrection("seperate", "separate"), "the fix seen once before Never learn was dropped")
        assertTrue(u.learnCorrection("seperate", "separate"))
    }

    @Test
    fun aSightingFixedByHandIsTakenBack() {
        val u = dict()
        u.learnTypedWord("gng", false)
        assertTrue(u.retractSighting("gng", name = false))
        u.learnTypedWord("gng", false)
        assertFalse(u.isLearnedWord("gng"), "typed twice, fixed both times: no word of the user's")
        // learned by this very sighting: back to seen once
        u.learnTypedWord("abt", false)
        u.learnTypedWord("abt", false)
        assertTrue(u.isLearnedWord("abt"))
        assertTrue(u.retractSighting("abt", name = false))
        assertFalse(u.isLearnedWord("abt"))
        u.learnTypedWord("abt", false)
        assertTrue(u.isLearnedWord("abt"), "seen once more, unfixed: learned as before")
        // used on purpose: kept, one use fewer
        repeat(5) { u.learnTypedWord("kaon", false) }
        assertTrue(u.retractSighting("kaon", name = false))
        assertTrue(u.isLearnedWord("kaon"))
        // a name is never forgotten here, even one learned by this very sighting
        repeat(2) { u.learnTypedWord("Arun", false) }
        u.retractSighting("Arun", name = true)
        assertTrue(u.isLearnedName("arun"))
        // picked: the user's
        u.learnPick("zorblax", false)
        u.retractSighting("zorblax", name = false)
        assertTrue(u.isLearnedWord("zorblax"))
        u.learningEnabled = false
        assertFalse(u.retractSighting("kaon", name = false), "nothing changes while learning is off")
    }

    @Test
    fun withNoPairAndNoShorthandAKeystrokeGetsThePredictionItself() {
        val u = dict()
        val engine = TestDicts.engine("en", user = u)
        val p = engine.predict("seperate", null, 3)
        assertTrue(p === engine.withHabits(p, null, ownCorrections = true, visible = 2), "nothing learned: the same object")
        // and nothing allocated on the way (a copy of the bar, the word folded to lower case...)
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val me = Thread.currentThread().id
        repeat(20_000) { engine.withHabits(p, null, ownCorrections = true, visible = 2) } // warmed up
        val before = bean.getThreadAllocatedBytes(me)
        repeat(20_000) { engine.withHabits(p, null, ownCorrections = true, visible = 2) }
        val perCall = (bean.getThreadAllocatedBytes(me) - before) / 20_000.0
        assertTrue(perCall < 8.0, "$perCall bytes allocated per keystroke with nothing learned")
        repeat(2) { u.learnCorrection("seperate", "separate") }
        assertEquals("separate", engine.withHabits(p, null, ownCorrections = true, visible = 2).autoCorrect?.text)
    }

    @Test
    fun aRealWordIsOnlyOfferedTheUsersPairACapitalIsKeptAndCapitalsAreLeftAlone() {
        val u = UserDictionary(clock = { day })
        val engine = TestDicts.engine("es", user = u)
        repeat(2) { u.learnCorrection("abrigado", "abrigada") }
        val p = engine.withHabits(engine.predict("abrigado", "va", 3), null, ownCorrections = true, visible = 2)
        assertEquals("abrigada", p.suggestions.first().text, "offered first")
        assertNull(p.autoCorrect, "a word of the dictionary is never changed by the user's pair")
        val en = TestDicts.engine("en", user = u)
        repeat(2) { u.learnCorrection("seperate", "separate") }
        assertEquals("Separate", en.withHabits(en.predict("Seperate", "is", 3), null, true, 2).autoCorrect?.text, "the capital is kept")
        assertTrue(en.withHabits(en.predict("SEPERATE", "is", 3), null, true, 2).suggestions.none { it.fromUser }, "all capitals: as typed")
    }
}
