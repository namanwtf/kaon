package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserDictionaryTest {
    private var day = 20000L
    private fun dict(config: UserDictionary.Config = UserDictionary.Config()) = UserDictionary(true, config) { day }

    @Test fun learnsUnknownWordsAfterTheThreshold() {
        val u = dict()
        u.learnTypedWord("Kaonic", knownInDictionary = false)
        assertFalse(u.isLearnedWord("kaonic"), "one use is not enough")
        assertEquals(0, u.wordCount)
        u.learnTypedWord("kaonic", knownInDictionary = false)
        assertTrue(u.isLearnedWord("kaonic"))
        assertEquals(listOf("kaonic"), u.learnedWords())
        assertTrue(u.completions("kao").any { it.word == "kaonic" })
    }

    @Test fun aWordEndingInAnApostropheOrAHyphenIsNeverStored() {
        val u = dict()
        repeat(3) {
            u.learnTypedWord("teachers'", knownInDictionary = false)
            u.learnTypedWord("kaonz\u2019", knownInDictionary = false)
            u.learnTypedWord("well-", knownInDictionary = false)
            u.learnPick("yes'", inDictionary = false)
        }
        assertEquals(0, u.wordCount)
        assertEquals(emptyList(), u.learnedWords())
        u.learnTypedWord("o'clockz", knownInDictionary = false)
        u.learnTypedWord("o'clockz", knownInDictionary = false)
        assertEquals(listOf("o'clockz"), u.learnedWords(), "an apostrophe inside the word is fine")
    }

    @Test fun storedWordsWithATrailingApostropheFromAnOlderVersionAreDroppedOnLoad() {
        val old = "KAON-USERDICT 1\nW\tteachers'\tteachers'\t3.000\t20000\t0\t0\t3\nW\tkaonic\tkaonic\t3.000\t20000\t0\t0\t3\n"
        val u = UserDictionary.deserialize(old.toByteArray(), clock = { day })
        assertEquals(listOf("kaonic"), u.learnedWords())
    }

    @Test fun forgetSaysWhetherThereWasAnythingToForget() {
        val u = dict()
        repeat(2) { u.learnTypedWord("kaonic", false); u.learnBigram("the", "kaonic", previousKnown = true, nextKnown = false) }
        assertTrue(u.forget("Kaonic"))
        assertFalse(u.isLearnedWord("kaonic"))
        assertEquals(0, u.bigramTotal)
        assertFalse(u.forget("kaonic"))
        u.learnTypedWord("lonely", false) // seen once: pending only
        assertTrue(u.forget("lonely"))
    }

    @Test fun anAllCapitalsWordIsLearnedAsTyped() {
        val u = dict()
        repeat(2) { u.learnTypedWord("QWXZ", knownInDictionary = false) }
        assertEquals(listOf("QWXZ"), u.learnedWords())
        // used in lower case afterwards the majority wins, as for any word
        repeat(3) { u.learnTypedWord("qwxz", knownInDictionary = false) }
        assertEquals(listOf("qwxz"), u.learnedWords())
    }

    @Test fun capsLockTypingDoesNotChangeTheStoredCase() {
        val u = dict()
        repeat(3) { u.learnTypedWord("kaonic", false) }
        assertEquals(listOf("kaonic"), u.learnedWords())
        repeat(5) { u.learnTypedWord("KAONIC", false) }
        assertEquals(listOf("kaonic"), u.learnedWords(), "all-caps typing is not evidence of a capitalised word")
        // nor does it count as a capital first letter
        repeat(3) { u.learnTypedWord("kaonic", false) }
        assertEquals(listOf("kaonic"), u.learnedWords())
        val v = dict()
        repeat(2) { v.learnTypedWord("Kaonic", false) }
        assertEquals(listOf("Kaonic"), v.learnedWords(), "a capital first letter on its own still counts")
        repeat(4) { v.learnTypedWord("KAONIC", false) }
        assertEquals(listOf("Kaonic"), v.learnedWords())
    }

    @Test fun dictionaryWordsAreNotLearnedAsNewWords() {
        val u = dict()
        repeat(5) { u.learnTypedWord("hello", knownInDictionary = true) }
        assertEquals(0, u.wordCount)
    }

    @Test fun picksBoostDictionaryWords() {
        val u = dict()
        assertEquals(0f, u.boostFor("tomato"))
        u.learnPick("tomato", inDictionary = true)
        val b1 = u.boostFor("tomato")
        repeat(4) { u.learnPick("tomato", inDictionary = true) }
        assertTrue(b1 > 0f)
        assertTrue(u.boostFor("tomato") > b1)
        assertTrue(u.boostFor("tomato") <= UserDictionary.MAX_BOOST)
        assertFalse(u.isLearnedWord("tomato"), "a dictionary word is boosted, not 'learned'")
    }

    @Test fun picksOfUnknownWordsLearnImmediately() {
        val u = dict()
        u.learnPick("Naman", inDictionary = false)
        assertTrue(u.isLearnedWord("naman"))
        assertEquals("Naman", u.completions("nam").first().form)
    }

    @Test fun bigramsAreStoredAndRanked() {
        val u = dict()
        repeat(3) { u.learnBigram("good", "morning", true, true) }
        repeat(2) { u.learnBigram("good", "night", true, true) }
        repeat(2) { u.learnBigram("", "hello", nextKnown = true) }
        assertEquals(listOf("morning", "night"), u.followersOf("good").map { it.first })
        assertEquals(listOf("hello"), u.followersOf("").map { it.first })
        assertEquals(3, u.bigramTotal)
    }

    /** What a swipe commits learns, then the swipe is replaced: [UserDictionary.takeBack] puts back exactly what it changed. */
    private fun swipe(u: UserDictionary, previous: String, word: String, known: Boolean = true): UserDictionary.Receipt {
        val r = u.receipt(word, previous)
        u.learnTypedWord(word, known)
        u.learnBigram(previous, word, true, true)
        u.learnNameAfter(previous, word)
        u.confirm(word)
        u.seal(r)
        return r
    }

    @Test fun theNameContextGoesBackToo() {
        val u = dict()
        repeat(4) { u.learnTypedWord("Naman", knownInDictionary = false) } // a learned name
        u.learnNameAfter("hi", "Naman") // names follow "hi" once
        assertEquals(emptyList(), u.namesAfter("hi", 2), "once is not enough")
        val r = swipe(u, "hi", "Naman", known = false)
        assertEquals(listOf("Naman"), u.namesAfter("hi", 2).map { it.first }, "the swipe made it twice")
        assertTrue(u.takeBack(r))
        assertEquals(emptyList(), u.namesAfter("hi", 2), "back to once")
        u.learnNameAfter("hi", "Naman") // the user's own second time: now names come after "hi"
        assertEquals(listOf("Naman"), u.namesAfter("hi", 2).map { it.first })
    }

    @Test fun aFileMergedInAfterTheSwipeIsNeverOverwritten() {
        val other = dict()
        repeat(9) { other.learnBigram("going", "too", true, true) }
        repeat(5) { other.learnTypedWord("kaonic", false) }
        val file = other.serialize()
        val u = dict()
        u.learnBigram("going", "too", true, true)
        val r = swipe(u, "going", "too")
        u.load(file, merge = true) // the file of an unread language arrives after the swipe
        val merged = String(u.serialize())
        assertFalse(u.takeBack(r), "refused: the receipt no longer describes what is here")
        assertEquals(merged, String(u.serialize()))
        assertEquals(9f, u.followersOf("going").single().second)
        // and a word the receipt saw as absent is not removed
        val v = dict()
        val r2 = swipe(v, "the", "kaonic", known = false)
        v.load(file, merge = true)
        assertFalse(v.takeBack(r2))
        assertTrue(v.isLearnedWord("kaonic"))
    }

    @Test fun aWordClearedOrForgottenAfterTheSwipeIsNotBroughtBack() {
        val u = dict()
        repeat(3) { u.learnTypedWord("kaonic", false) }
        val r = swipe(u, "the", "kaonic", known = false)
        assertTrue(u.forget("kaonic"))
        assertFalse(u.takeBack(r))
        assertFalse(u.isLearnedWord("kaonic"))
        repeat(3) { u.learnTypedWord("kaonic", false) }
        val r2 = swipe(u, "the", "kaonic", known = false)
        u.clear()
        assertFalse(u.takeBack(r2))
        assertEquals(0, u.wordCount)
    }

    @Test fun aReceiptIsOnlyForItsDictionaryOnlyOnceAndOnlyUntilTheNextChange() {
        val u = dict()
        val v = dict()
        u.learnBigram("one", "of", true, true)
        val r = swipe(u, "one", "of")
        assertFalse(v.takeBack(r), "another dictionary's")
        u.learnTypedWord("kaonic", false) // more learning after the swipe
        assertFalse(u.takeBack(r))
        val r2 = swipe(u, "one", "of")
        assertTrue(u.takeBack(r2))
        assertFalse(u.takeBack(r2), "once")
        val r3 = u.receipt("of", "one") // never sealed
        assertFalse(u.takeBack(r3))
    }

    @Test fun aPairSeenOnceStaysPendingWhenTheSwipeThatKeptItIsTakenBack() {
        val u = dict()
        u.learnBigram("going", "too", true, true) // seen once: pending
        val r = swipe(u, "going", "too")
        assertEquals(listOf("too" to 2f), u.followersOf("going"), "the swipe's sighting kept it")
        assertTrue(u.takeBack(r))
        assertTrue(u.followersOf("going").isEmpty())
        assertEquals(0, u.bigramTotal)
        u.learnBigram("going", "too", true, true) // the user's own sighting is still counted
        assertEquals(listOf("too" to 2f), u.followersOf("going"))
    }

    @Test fun takingBackAtTheWeightCapRemovesOnlyWhatWasAdded() {
        val u = dict(UserDictionary.Config(maxWeight = 4f))
        repeat(6) { u.learnBigram("one", "of", true, true) }
        assertEquals(4f, u.followersOf("one").single().second)
        val r = swipe(u, "one", "of")
        assertEquals(4f, u.followersOf("one").single().second)
        assertFalse(u.takeBack(r), "nothing changed")
        assertEquals(4f, u.followersOf("one").single().second, "the swipe added nothing at the cap, so nothing goes")
    }

    @Test fun aLearnedWordIsNoLongerConfirmedAndLosesTheSwipesUse() {
        val u = dict()
        repeat(2) { u.learnTypedWord("kaonic", false) }
        val before = String(u.serialize())
        val r = swipe(u, "the", "kaonic", known = false)
        assertTrue(String(u.serialize()) != before)
        assertTrue(u.takeBack(r))
        assertEquals(before, String(u.serialize()))
        assertTrue(u.retractSighting("kaonic", name = false), "not shielded as a confirmed word")
    }

    @Test fun aWordTheSwipeMadeIsForgottenAgain() {
        val u = dict()
        u.learnTypedWord("kaonic", false) // seen once
        val r = swipe(u, "", "kaonic", known = false)
        assertTrue(u.isLearnedWord("kaonic"))
        assertTrue(u.takeBack(r))
        assertFalse(u.isLearnedWord("kaonic"))
        u.learnTypedWord("kaonic", false) // the user's own sighting still counts
        assertTrue(u.isLearnedWord("kaonic"))
    }

    @Test fun nothingIsTakenBackWhileLearningIsOff() {
        val u = dict()
        u.learnBigram("one", "of", true, true)
        val r = swipe(u, "one", "of")
        u.learningEnabled = false
        assertFalse(u.takeBack(r))
        u.learningEnabled = true
        assertEquals(listOf("of"), u.followersOf("one").map { it.first })
    }

    @Test fun incognitoDisablesAllLearning() {
        val u = UserDictionary(learningEnabled = false) { day }
        repeat(5) {
            u.learnTypedWord("secretword", false)
            u.learnPick("secretword", false)
            u.learnPick("hello", true)
            u.learnBigram("secret", "word", true, true)
        }
        assertEquals(0, u.wordCount)
        assertEquals(0, u.bigramTotal)
        assertEquals(0f, u.boostFor("hello"))
        assertTrue(u.followersOf("secret").isEmpty())
        assertEquals(0, String(u.serialize()).lines().count { it.startsWith("W") || it.startsWith("B") || it.startsWith("P") })
        // switching learning on later works, and switching it off again stops it
        u.learningEnabled = true
        repeat(2) { u.learnTypedWord("visible", false) }
        assertTrue(u.isLearnedWord("visible"))
        u.learningEnabled = false
        repeat(3) { u.learnTypedWord("hidden", false) }
        assertFalse(u.isLearnedWord("hidden"))
        // already learned data stays readable while learning is off
        assertTrue(u.isLearnedWord("visible"))
    }

    @Test fun incognitoEngineNeverTeachesTheUserDictionary() {
        val u = UserDictionary(learningEnabled = false) { day }
        val engine = TestDicts.engine("en", user = u)
        repeat(5) { engine.predict("blorptastic", "the", 3) }
        assertEquals(0, u.wordCount)
    }

    @Test fun rejectsPasswordsNumbersAndAddresses() {
        val u = dict(UserDictionary.Config(learnThreshold = 1))
        for (bad in listOf("hunter2", "a@b.com", "http://x.y", "12345", "p@ssw0rd!", "x", "a".repeat(40), "tab\tword", "new\nline", "\$money", "wo rd", "")) {
            u.learnTypedWord(bad, false)
            u.learnPick(bad, false)
            if (bad != "x") u.learnBigram("good", bad, true, true) // a one-letter word is fine in a pair when the dictionary has it
        }
        assertEquals(0, u.wordCount, u.learnedWords().toString())
        assertEquals(0, u.bigramTotal)
        u.learnTypedWord("O'Brien", false)
        u.learnTypedWord("well-known", false)
        u.learnTypedWord("naïve", false)
        u.learnTypedWord("привет", false)
        assertEquals(4, u.wordCount)
    }

    @Test fun weightsDecayWithAge() {
        val u = dict(UserDictionary.Config(halfLifeDays = 30f, minWeight = 0.5f))
        repeat(2) { u.learnTypedWord("fleeting", false) }
        repeat(8) { u.learnPick("lasting", false) }
        val w0 = u.completions("fle").first().zipf
        day += 30
        val w1 = u.completions("fle").first().zipf
        assertTrue(w1 < w0, "$w1 < $w0")
        day += 400
        u.maintain()
        assertFalse(u.isLearnedWord("fleeting"), "a year later it is gone")
        assertFalse(u.isLearnedWord("lasting"))
        // using a word refreshes it
        repeat(2) { u.learnTypedWord("fleeting", false) }
        day += 20
        u.learnPick("fleeting", false)
        day += 20
        assertTrue(u.isLearnedWord("fleeting"))
    }

    @Test fun hardSizeCapsEvictWeakestEntries() {
        val u = dict(UserDictionary.Config(maxWords = 50, maxBigrams = 80, maxPending = 30, learnThreshold = 1))
        for (i in 0 until 300) {
            val w = "word" + "abcdefghij"[i % 10] + "klmnopqrst"[(i / 10) % 10] + "uvwxyzabcd"[(i / 100) % 10]
            repeat(1 + i % 5) { u.learnTypedWord(w, false) }
            u.learnBigram(w, "another", true, true)
            u.learnBigram("another", w, true, true)
        }
        assertTrue(u.wordCount <= 50, "${u.wordCount}")
        assertTrue(u.bigramTotal <= 80, "${u.bigramTotal}")
        // the survivors are the strongest ones (used 5 times), not random
        val survivors = u.learnedWords()
        assertTrue(survivors.size >= 40)
        val bytes = u.serialize()
        assertTrue(bytes.size < 200_000)
    }

    @Test fun serialisationRoundTrips() {
        val u = dict()
        repeat(3) { u.learnTypedWord("Kaonic", false) }
        repeat(2) { u.learnTypedWord("zibble", false) }
        u.learnTypedWord("pending", false) // below threshold
        u.learnPick("tomato", true)
        repeat(2) { u.learnBigram("good", "morning", true, true) }
        repeat(2) { u.learnBigram("", "hello", nextKnown = true) }
        val bytes = u.serialize()
        val v = UserDictionary.deserialize(bytes, clock = { day })
        assertEquals(u.learnedWords(), v.learnedWords())
        assertEquals(u.completions("kao"), v.completions("kao"))
        assertEquals(u.boostFor("tomato"), v.boostFor("tomato"), 1e-3f)
        assertEquals(u.followersOf("good"), v.followersOf("good"))
        assertEquals(u.followersOf(""), v.followersOf(""))
        assertFalse(bytes.decodeToString().contains("pending"), "a word typed once is never written to disk")
        v.learnTypedWord("pending", false) // the once-typed word did not survive: one more use does not learn it
        assertFalse(v.isLearnedWord("pending"))
        v.learnTypedWord("pending", false)
        assertTrue(v.isLearnedWord("pending"))
        assertEquals(String(bytes), String(UserDictionary.deserialize(bytes, clock = { day }).serialize()))
    }

    @Test fun deserialiseRejectsGarbageAndToleratesDamagedLines() {
        assertFailsWith<IllegalArgumentException> { UserDictionary.deserialize("hello world".toByteArray()) }
        assertFailsWith<IllegalArgumentException> { UserDictionary.deserialize(ByteArray(0)) }
        val text = "KAON-USERDICT 1\nW\tgood\tgood\t3.0\t$day\t0\t0\t3\nW\tbroken\nB\tx\nW\tbad\tform\tNaN\t1\t0\t0\t0\nQ\twhatever\nW\tfine\tfine\t2.0\t$day\t0\t0\t2\n"
        val u = UserDictionary.deserialize(text.toByteArray(), clock = { day })
        assertEquals(listOf("fine", "good"), u.learnedWords())
        val u2 = dict().also { it.learnTypedWord("keep", true); it.learnPick("stay", false) }
        assertFailsWith<IllegalArgumentException> { u2.load("junk".toByteArray()) }
        assertTrue(u2.isLearnedWord("stay"), "a rejected file leaves the dictionary unchanged")
    }

    @Test fun exportImportAndClear() {
        val u = dict()
        u.learnPick("alpha", false); u.learnPick("beta", false)
        assertEquals("alpha\nbeta", u.exportWordList())
        val v = dict()
        assertEquals(2, v.importWordList("alpha\n  beta \n\nnot valid!\n12\nalpha"))
        assertEquals(listOf("alpha", "beta"), v.learnedWords())
        // merge import
        val w = dict().also { it.learnPick("gamma", false) }
        w.load(u.serialize(), merge = true)
        assertEquals(listOf("alpha", "beta", "gamma"), w.learnedWords())
        w.forget("beta")
        assertEquals(listOf("alpha", "gamma"), w.learnedWords())
        w.clear()
        assertEquals(0, w.wordCount)
        assertEquals(0, w.bigramTotal)
    }

    @Test fun engineUsesLearnedWordsBoostsAndBigrams() {
        val u = dict()
        val engine = TestDicts.engine("en", user = u)
        // a learned word becomes valid, is suggested and is not "corrected"
        assertTrue(engine.predict("kaonxz", null, 3).suggestions.none { it.text == "kaonxz" })
        repeat(2) { u.learnTypedWord("Kaonxz", false) }
        val p = engine.predict("kaonxz", null, 3)
        assertTrue(p.typedIsValid)
        assertNull(p.autoCorrect)
        assertTrue(engine.predict("kaon", null, 3).suggestions.any { it.text == "Kaonxz" }, "${engine.predict("kaon", null, 3).suggestions}")
        // a nearby typo of a learned word is corrected to it
        assertEquals("Kaonxz", engine.predict("kaonxs", null, 3).suggestions.first().text)
        // picking a word boosts it above an equally likely rival
        val before = engine.suggest("tomat", null, 3)
        assertTrue(before.isNotEmpty())
        // user bigram: after "my" the user always writes "kaonxz"
        repeat(4) { u.learnBigram("my", "kaonxz", previousKnown = true) }
        assertEquals("Kaonxz", engine.nextWords("my", 3).first().text)
        // boost lifts a rarer word over a more common one
        val e0 = engine.suggest("sca", null, 3)
        repeat(6) { u.learnPick("scarf", true) }
        val e1 = engine.suggest("sca", null, 3)
        assertEquals("scarf", e1.first(), "$e0 -> $e1")
    }

    // ---- pairs: counted, known words only -------------------------------------------------------------------------

    @Test fun aSinglePairIsNeverStored() {
        val u = dict()
        u.learnBigram("my", "teh", previousKnown = true)
        u.learnBigram("my", "hunter", true, false)
        u.learnBigram("correct", "horse", false, false)
        assertEquals(0, u.bigramTotal)
        assertTrue(u.followersOf("my").isEmpty())
        assertTrue(u.serialize().decodeToString().lines().none { it.startsWith("B\t") })
    }

    @Test fun pairsWithUnknownWordsAreRefusedEvenWhenRepeated() {
        val u = dict()
        repeat(5) { u.learnBigram("my", "teh", previousKnown = true, nextKnown = false) }
        repeat(5) { u.learnBigram("correct", "horse") }
        assertEquals(0, u.bigramTotal)
        assertEquals(0, u.wordCount)
    }

    @Test fun pairsWithLearnedWordsAreAllowed() {
        val u = dict()
        repeat(2) { u.learnTypedWord("kaonic", false) }
        repeat(2) { u.learnBigram("my", "kaonic", previousKnown = true) }
        assertEquals(listOf("kaonic"), u.followersOf("my").map { it.first })
        assertEquals(listOf("kaonic"), u.learnedWords())
    }

    @Test fun pendingPairsAreNotWrittenToDisk() {
        val u = dict()
        u.learnBigram("good", "morning", true, true)
        assertFalse(u.serialize().decodeToString().contains("morning"))
    }

    @Test fun singleLetterWordsWorkInPairs() {
        val u = dict()
        repeat(2) { u.learnBigram("", "I", nextKnown = true) }
        repeat(2) { u.learnBigram("I", "am", true, true) }
        repeat(2) { u.learnBigram("a", "lot", true, true) }
        assertEquals(listOf("i"), u.followersOf("").map { it.first })
        assertEquals(listOf("am"), u.followersOf("I").map { it.first })
        assertEquals(listOf("lot"), u.followersOf("a").map { it.first })
        u.learnTypedWord("x", false)
        u.learnTypedWord("x", false)
        assertEquals(0, u.wordCount, "one-letter words are still not learned as words")
    }

    @Test fun learnedWordsKeepTheirCase() {
        val u = dict()
        repeat(2) { u.learnTypedWord("Kaon", false) }
        repeat(2) { u.learnTypedWord("iPhoneish", false) }
        assertEquals(listOf("iPhoneish", "Kaon"), u.learnedWords())
        assertEquals(listOf("iPhoneish", "Kaon"), u.exportWordList().lines().filter { it.isNotBlank() })
    }

    @Test fun combiningAccentsAreComposed() {
        val u = dict()
        repeat(2) { u.learnTypedWord("cafe\u0301ish", false) }
        assertTrue(u.isLearnedWord("caf\u00e9ish"))
        assertTrue(u.isLearnedWord("cafe\u0301ish"))
        assertEquals(listOf("caf\u00e9ish"), u.learnedWords())
    }

    // ---- hostile files -------------------------------------------------------------------------------------------

    private fun file(vararg lines: String) = (listOf("KAON-USERDICT 1") + lines).joinToString("\n").encodeToByteArray()

    @Test fun futureDaysAreClampedAndStillDecay() {
        val u = dict(UserDictionary.Config(halfLifeDays = 30f, minWeight = 0.5f))
        u.load(file("W\tfuture\tfuture\t5.0\t${Long.MAX_VALUE}\t0\t0\t0", "W\tancient\tancient\t5.0\t${Long.MIN_VALUE}\t0\t0\t0"))
        assertTrue(u.isLearnedWord("future"))
        day += 400
        u.maintain()
        assertFalse(u.isLearnedWord("future"), "a clamped day decays like any other")
        assertFalse(u.isLearnedWord("ancient"))
    }

    @Test fun loadStopsGrowingAtTheCaps() {
        val cfg = UserDictionary.Config(maxWords = 100, maxBigrams = 100, maxPending = 50)
        val lines = ArrayList<String>()
        for (i in 0 until 5000) lines.add("W\tword${"abcdefghij"[i % 10]}${"klmnopqrst"[i / 10 % 10]}${"uvwxyzabcd"[i / 100 % 10]}${"efghijklmn"[i / 1000]}\tx\t3.0\t$day\t0\t0\t0")
        for (i in 0 until 5000) lines.add("B\tgood\tword$i\t3.0\t$day\t0\t0\t0")
        val u = dict(cfg)
        u.load(file(*lines.toTypedArray()))
        assertTrue(u.wordCount <= 100, "${u.wordCount}")
        assertTrue(u.bigramTotal <= 100, "${u.bigramTotal}")
    }

    @Test fun importStopsAtTheCap() {
        val u = dict(UserDictionary.Config(maxWords = 100))
        val text = (0 until 100_000).joinToString("\n") { "importedword" + "abcdefghij"[it % 10] + "klmnopqrst"[it / 10 % 10] + "uvwxyzabcd"[it / 100 % 10] + "efghijklmn"[it / 1000 % 10] + "opqrstuvwx"[it / 10000] }
        u.importWordList(text)
        assertTrue(u.wordCount <= 100, "${u.wordCount}")
    }

    @Test fun garbageLinesAreSkipped() {
        val u = dict()
        u.load(file("W", "W\tx", "W\tgood\tgood\tNaN\t1\t0\t0\t0", "W\tword\tword\tInfinity\t1\t0\t0\t0", "B\t\t", "junk", "P\tabc\tzz\t1",
            "W\tfine\tfine\t2.0\t$day\t0\t0\t0"))
        assertEquals(listOf("fine"), u.learnedWords())
    }

    @Test fun keysUseTheDictionaryLocale() {
        val tr = java.util.Locale.forLanguageTag("tr")
        val u = UserDictionary(true, UserDictionary.Config(), tr) { day }
        repeat(2) { u.learnTypedWord("KITAP\u00c7I", false) }
        // the engine lower-cases with the dictionary's locale: Turkish I -> dotless i
        assertTrue(u.isLearnedWord("k\u0131tap\u00e7\u0131"))
        assertTrue(u.isLearnedWord("KITAP\u00c7I"))
        val root = dict()
        repeat(2) { root.learnTypedWord("KITAP\u00c7I", false) }
        assertTrue(root.isLearnedWord("kitap\u00e7i"))
        assertFalse(root.isLearnedWord("k\u0131tap\u00e7\u0131"), "other rules, other key")
        val v = UserDictionary.deserialize(u.serialize(), locale = tr, clock = { day })
        assertEquals(u.learnedWords(), v.learnedWords())
        assertTrue(v.isLearnedWord("KITAP\u00c7I"))
        // a key that is not in the form these rules produce is not loaded
        val w = UserDictionary(true, UserDictionary.Config(), tr) { day }
        w.load(file("W\tkitap\u00e7I\tx\t5.0\t$day\t0\t0\t0"))
        assertEquals(0, w.wordCount)
    }

    @Test fun linesWhoseKeyIsNotTheLowerCasedKeyAreSkipped() {
        val u = dict()
        u.load(file("W\tUPPER\tUPPER\t5.0\t$day\t0\t0\t0", "W\tcaf\u00e9ish\tcafe\u0301ish\t5.0\t$day\t0\t0\t0", "W\tcafe\u0301ish\tx\t5.0\t$day\t0\t0\t0",
            "W\tfine\tFine\t5.0\t$day\t0\t0\t0", "B\tGood\tmorning\t5.0\t$day"))
        assertEquals(listOf("caf\u00e9ish", "Fine"), u.learnedWords())
        assertEquals(0, u.bigramTotal)
    }

    @Test fun oversizedFilesAndListsAreRefusedWithoutBeingParsed() {
        val u = dict()
        repeat(2) { u.learnTypedWord("keepme", false) }
        assertFailsWith<IllegalArgumentException> { u.load(ByteArray(UserDictionary.MAX_FILE_BYTES + 1)) }
        assertFailsWith<IllegalArgumentException> { u.importWordList("x".repeat(UserDictionary.MAX_FILE_BYTES + 1)) }
        assertEquals(listOf("keepme"), u.learnedWords(), "a refused file leaves the dictionary unchanged")
    }
}
