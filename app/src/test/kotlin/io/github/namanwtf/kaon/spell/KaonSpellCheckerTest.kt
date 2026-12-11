package io.github.namanwtf.kaon.spell

import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import io.github.namanwtf.kaon.ime.DictionarySource
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.prediction.UserDictionary
import io.github.namanwtf.kaon.settings.KaonPrefs.Defaults as KaonPrefsDefaults
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The spell checker on Kaon's shipped dictionaries: typos are marked with suggestions, dictionary words are not, learned and
 * own words never come out of it (and are words only behind their setting), links and numbers are left alone, the places in
 * the sentence are right, a private field gets no answer, and the keyboard's dictionaries are shared but never displaced.
 * Then Android's form of the answers, through the real session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KaonSpellCheckerTest {
    /** Every dictionary file read, by language. */
    private val reads = ArrayList<String>()
    private val keyboard = KdicDictionaries(object : DictionarySource by PredictionTestSupport.source {
        override fun open(language: String): InputStream {
            synchronized(reads) { reads += language }
            return PredictionTestSupport.source.open(language)
        }
    })
    private val users = HashMap<String, UserDictionary>()
    private var layouts = listOf("en_qwerty")
    private var acceptLearned = false
    /** How often the spell checker asked about learned words. */
    private var learnedAsked = 0

    private val resources = SpellResources(
        keyboard = keyboard,
        learnedWord = { lang, word ->
            learnedAsked++
            users[lang]?.isLearnedWord(word) == true
        },
        settings = { SpellResources.Settings(layouts, acceptLearned) },
        layouts = SwipeTestSupport.repo,
    )
    private var privateField = false
    private val checker = KaonSpellChecker(resources, isPrivate = { privateField })

    private fun sentence(text: String, locale: String? = "en_US", max: Int = 5) = checker.checkSentences(listOf(text), locale, max).single()

    private fun at(placed: List<KaonSpellChecker.Placed>, text: String, word: String): KaonSpellChecker.Placed {
        // the word on its own, not inside another ("is" in "This")
        val start = Regex("(?<![\\p{L}\\p{N}@.])" + Regex.escape(word) + "(?![\\p{L}\\p{N}])").find(text)!!.range.first
        return placed.single { it.start == start }.also { assertEquals(word.length, it.length, word) }
    }

    @Test
    fun aTypoIsMarkedWithSuggestionsAndAWordIsNot() {
        val text = "This is a smple sentence with a typo."
        val placed = sentence(text)
        val typo = at(placed, text, "smple").answer
        assertEquals(KaonSpellChecker.Verdict.TYPO, typo.verdict)
        assertTrue(typo.suggestions.isNotEmpty() && typo.suggestions.size <= 5, typo.toString())
        assertTrue(typo.suggestions.any { it == "simple" || it == "sample" }, typo.toString())
        for (w in listOf("This", "is", "sentence", "with", "typo")) assertEquals(KaonSpellChecker.Verdict.KNOWN, at(placed, text, w).answer.verdict, w)
        // the single-letter "a" is not looked at, so it gets no answer either way
        assertEquals(KaonSpellChecker.Verdict.UNKNOWN, placed.single { it.start == text.indexOf("a smple") }.answer.verdict)
    }

    @Test
    fun aSureCorrectionIsRecommendedInTheCaseItWasTyped() {
        val a = checker.checkWords(listOf("teh"), "en_US", 5, sequential = false).single()!!
        assertEquals(KaonSpellChecker.Verdict.TYPO, a.verdict)
        assertEquals("the", a.suggestions.first())
        assertTrue(a.recommended, "auto-correct would type 'the': the app may offer it first")
        val capital = checker.checkWords(listOf("Recieve"), "en_US", 5, sequential = false).single()!!
        assertEquals("Receive", capital.suggestions.first())
    }

    @Test
    fun theOffsetsOfEverySentenceArePlacesInItsOwnText() {
        val texts = listOf("Helo there", "  I realy  think so.", "nothing wrong here")
        val all = checker.checkSentences(texts, "en_US", 3)
        assertEquals(3, all.size)
        assertEquals(listOf("Helo", "there"), all[0].map { texts[0].substring(it.start, it.start + it.length) })
        val second = all[1].filter { it.answer.verdict == KaonSpellChecker.Verdict.TYPO }
        assertEquals(listOf("realy"), second.map { texts[1].substring(it.start, it.start + it.length) })
        assertEquals(4, second.single().start)
        assertTrue(all[2].none { it.answer.verdict == KaonSpellChecker.Verdict.TYPO })
    }

    /** A user who taught Kaon "zorblax" (learned), "Kaonverse" (an own word) and "qwzzt" -> "zorblax" (a correction pair). */
    private fun teach(): UserDictionary {
        val user = users.getOrPut("en") { UserDictionary(locale = java.util.Locale.ENGLISH) }
        repeat(6) { user.learnTypedWord("zorblax", knownInDictionary = false) }
        user.setOwnWords(listOf("Kaonverse"))
        repeat(5) { user.learnCorrection("qwzzt", "zorblax") }
        repeat(5) { user.learnCorrection("helo", "zorblax") }
        assertTrue(user.isLearnedWord("zorblax") && user.isLearnedWord("Kaonverse"))
        assertEquals("zorblax", user.correctionFor("qwzzt"), "the pair is taught")
        assertEquals("zorblax", user.correctionFor("helo"))
        return user
    }

    /** Every suggestion the spell checker gives for [words], word by word and in a sentence. */
    private fun allSuggestions(words: List<String>): List<String> =
        checker.checkWords(words, "en_US", 5, sequential = false).flatMap { it?.suggestions.orEmpty() } +
            sentence(words.joinToString(" "), max = 5).flatMap { it.answer.suggestions }

    @Test
    fun withTheSettingOffLearnedWordsAreTyposAndNeverSuggested() {
        teach()
        assertTrue(!KaonPrefsDefaults.SPELL_ACCEPT_LEARNED, "off by default")
        val text = "my zorblax and Kaonverse and qwzzt"
        val placed = sentence(text)
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(placed, text, "zorblax").answer.verdict, "a learned-only word is marked")
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(placed, text, "Kaonverse").answer.verdict, "an own word is marked")
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(placed, text, "qwzzt").answer.verdict)
        assertEquals(0, learnedAsked, "with the setting off the learned words are not even asked about")
        // near the learned words, their beginnings, and the typed side of a taught pair: never a learned word
        val suggested = allSuggestions(listOf("zorblx", "zorblac", "zorb", "zorbla", "Kaonvers", "Kaonv", "qwzzt", "helo", "zor"))
        assertTrue(suggested.none { it.equals("zorblax", true) || it.equals("Kaonverse", true) }, suggested.toString())
        // the typed side of a taught pair still gets the dictionary's fixes
        assertTrue(checker.checkWords(listOf("helo"), "en_US", 5, sequential = false).single()!!.suggestions.isNotEmpty())
    }

    @Test
    fun withTheSettingOnLearnedWordsAreWordsButStillNeverSuggested() {
        teach()
        acceptLearned = true
        val text = "my zorblax and Kaonverse and qwzzt"
        val placed = sentence(text)
        assertEquals(KaonSpellChecker.Verdict.KNOWN, at(placed, text, "zorblax").answer.verdict)
        assertEquals(KaonSpellChecker.Verdict.KNOWN, at(placed, text, "Kaonverse").answer.verdict)
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(placed, text, "qwzzt").answer.verdict, "a taught pair's typed side is no word")
        assertTrue(learnedAsked > 0)
        val suggested = allSuggestions(listOf("zorblx", "zorblac", "zorb", "zorbla", "Kaonvers", "Kaonv", "qwzzt", "helo", "zor"))
        assertTrue(suggested.none { it.equals("zorblax", true) || it.equals("Kaonverse", true) }, suggested.toString())
        // and off again: marked again at once
        acceptLearned = false
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(sentence(text), text, "zorblax").answer.verdict)
    }

    @Test
    fun completionsOfTheWordTypedAreNeverOffered() {
        // a spelling fix is a word of the same length give or take an edit, never a guess of how the word goes on
        for (typed in listOf("beautifu", "recie", "tomorro", "definatel")) {
            val a = checker.checkWords(listOf(typed), "en_US", 5, sequential = false).single()!!
            assertEquals(KaonSpellChecker.Verdict.TYPO, a.verdict, typed)
            assertTrue(a.suggestions.none { it.length > typed.length + 2 }, "$typed: ${a.suggestions}")
        }
    }

    @Test
    fun nothingIsLearnedFromTheTextChecked() {
        val user = users.getOrPut("en") { UserDictionary(locale = java.util.Locale.ENGLISH) }
        val before = user.serialize().toList()
        repeat(10) { sentence("blorptastic wrods are blorptastic") }
        assertEquals(before, user.serialize().toList(), "the spell checker changed the learned words")
        assertTrue(!user.isLearnedWord("blorptastic"))
    }

    @Test
    fun linksAddressesNumbersAndTagsAreLeftAlone() {
        val text = "Mail nmae@exmaple.com or see https://kaon.exmaple/x and wwww.exmaple.org, 12345 2nd mp3 #kaonn @naamn ASAP iPhonee"
        val placed = sentence(text)
        assertTrue(placed.none { it.answer.verdict == KaonSpellChecker.Verdict.TYPO }, placed.joinToString { text.substring(it.start, it.start + it.length) + "=" + it.answer })
        // reported as not checked, so an old underline there goes
        assertEquals(KaonSpellChecker.Verdict.UNKNOWN, at(placed, text, "nmae@exmaple.com").answer.verdict)
    }

    @Test
    fun aPrivateFieldGetsNoAnswerAtAll() {
        privateField = true
        assertEquals(listOf(emptyList()), checker.checkSentences(listOf("This is a smple sentence"), "en_US", 5))
        assertEquals(listOf(null, null), checker.checkWords(listOf("smple", "word"), "en_US", 5, sequential = true))
        assertEquals(0, resources.ownCount(), "nothing was even read")
    }

    @Test
    fun aLanguageThatIsNotSwitchedOnIsNotChecked() {
        val placed = sentence("Das ist ein Beispeil", locale = "de_DE")
        assertTrue(placed.all { it.answer.verdict == KaonSpellChecker.Verdict.UNKNOWN }, placed.map { it.answer }.toString())
        layouts = listOf("en_qwerty", "de_qwertz")
        val text = "Das ist ein Beispeil"
        val de = sentence(text, locale = "de_DE")
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(de, text, "Beispeil").answer.verdict)
        assertTrue(at(de, text, "Beispeil").answer.suggestions.contains("Beispiel"))
    }

    @Test
    fun aWordInAnotherAlphabetIsCheckedOnlyInASwitchedOnLanguageOfIt() {
        val text = "I said привет and привт"
        assertTrue(sentence(text).none { it.answer.verdict == KaonSpellChecker.Verdict.TYPO }, "Russian is not switched on")
        layouts = listOf("en_qwerty", "ru_jcuken")
        val placed = sentence(text)
        assertEquals(KaonSpellChecker.Verdict.KNOWN, at(placed, text, "привет").answer.verdict)
        assertEquals(KaonSpellChecker.Verdict.TYPO, at(placed, text, "привт").answer.verdict)
    }

    @Test
    fun hinglishWordsAreWordsInEnglishWhenHinglishIsOn() {
        val text = "kya haal hai yaar"
        assertTrue(sentence(text).count { it.answer.verdict == KaonSpellChecker.Verdict.TYPO } >= 2, "English alone does not know Hinglish")
        layouts = listOf("en_qwerty", "hi_latn_qwerty")
        assertTrue(sentence(text).none { it.answer.verdict == KaonSpellChecker.Verdict.TYPO }, sentence(text).map { it.answer }.toString())
        // and the Hinglish subtype checks with the Hinglish dictionary first
        val hi = checker.checkWords(listOf("kyaa"), "hi_ZZ", 3, sequential = false).single()!!
        assertTrue(hi.verdict != KaonSpellChecker.Verdict.UNKNOWN)
    }

    @Test
    fun elisionAndPossessivesAreWords() {
        layouts = listOf("fr_azerty", "en_qwerty")
        val fr = sentence("l'homme qu'il aime", locale = "fr_FR")
        assertTrue(fr.all { it.answer.verdict != KaonSpellChecker.Verdict.TYPO }, fr.map { it.answer }.toString())
        val en = sentence("the dog's bowl and John's", locale = "en_US")
        assertTrue(en.none { it.answer.verdict == KaonSpellChecker.Verdict.TYPO }, en.map { it.answer }.toString())
    }

    @Test
    fun theKeyboardsDictionaryIsSharedAndNeverDisplaced() {
        val held = assertNotNull(keyboard.get("en_qwerty"))
        assertSame(held, resources.dictionary("en"))
        assertEquals(0, resources.ownCount(), "the keyboard's dictionary is not read again")
        layouts = listOf("en_qwerty", "de_qwertz")
        sentence("Das ist gut", locale = "de_DE")
        assertEquals(1, resources.ownCount(), "German is read for the spell checker alone")
        assertSame(held, keyboard.peek("en_qwerty"), "the keyboard still types English with the same dictionary")
        assertNull(keyboard.peekOther("de"), "and German was not put into the keyboard's slots")
        assertEquals(1, keyboard.heldCount())
        // once the keyboard holds German, the spell checker's own copy goes
        val de = keyboard.get("de_qwertz")
        assertSame(de, resources.dictionary("de"))
        assertEquals(0, resources.ownCount())
        resources.release()
        assertEquals(0, resources.ownCount())
        assertSame(de, keyboard.peek("de_qwertz"), "releasing the spell checker leaves the keyboard alone")
    }

    @Test
    fun sixLanguagesInTurnReadEachDictionaryOncePerTurnAndHoldAtMostThree() {
        keyboard.release()
        val languages = listOf("de", "fr", "es", "it", "pt", "nl")
        repeat(2) {
            for (lang in languages) {
                val plan = SpellLanguages.Plan(lang, emptyList())
                val before = reads.size
                val first = assertNotNull(resources.lexicon(plan), lang)
                // every word after the first: the same lexicon, nothing read again
                repeat(25) { assertSame(first, resources.lexicon(plan), lang) }
                assertEquals(1, reads.size - before, "$lang: read once for its turn, not once per word: ${reads.takeLast(5)}")
                assertTrue(resources.heldCount() <= SpellResources.MAX_OWN, "$lang: ${resources.heldCount()} dictionaries held")
                assertTrue(resources.ownCount() <= SpellResources.MAX_OWN)
            }
        }
        // the last three stay: going back to one of them reads nothing
        val before = reads.size
        for (lang in languages.takeLast(3)) repeat(10) { resources.lexicon(SpellLanguages.Plan(lang, emptyList())) }
        assertEquals(before, reads.size)
        // a plan with other languages counts its copies against the same cap
        resources.lexicon(SpellLanguages.Plan("de", listOf("nl", "pt")))
        assertTrue(resources.heldCount() <= SpellResources.MAX_OWN, "${resources.heldCount()} dictionaries held")
        assertEquals(0, keyboard.heldCount(), "the keyboard's slots were never used")
        resources.release()
        assertEquals(0, resources.heldCount())
    }

    @Test
    fun aDictionaryTheKeyboardLetGoIsNotKeptByALexicon() {
        val en = assertNotNull(keyboard.get("en_qwerty"))
        val plan = SpellLanguages.Plan("en", emptyList())
        val lexicon = resources.lexicon(plan)
        assertEquals(0, resources.heldCount(), "the keyboard's dictionary is not counted as the spell checker's")
        keyboard.release()
        assertTrue(resources.lexicon(plan) !== lexicon, "made again from the spell checker's own copy")
        assertTrue(resources.dictionary("en") !== en)
        assertEquals(1, resources.heldCount())
    }

    @Test
    fun releaseLetsGoOfTheSpellCheckersOwnCopies() {
        keyboard.release()
        sentence("one two three")
        assertEquals(1, resources.ownCount())
        resources.release()
        assertEquals(0, resources.ownCount())
        assertEquals(0, keyboard.heldCount())
    }

    @Test
    fun theWorkPerCallIsCapped() {
        val capped = KaonSpellChecker(resources, isPrivate = { false }, limits = KaonSpellChecker.Limits(maxWords = 5, maxSuggested = 1))
        val text = (1..20).joinToString(" ") { "wrod" }
        val placed = capped.checkSentences(listOf(text), "en_US", 5).single()
        assertEquals(5, placed.size, "words past the cap get no answer")
        assertEquals(1, placed.count { it.answer.suggestions.isNotEmpty() }, "one typo given suggestions, the rest only marked")
        assertTrue(placed.all { it.answer.verdict == KaonSpellChecker.Verdict.TYPO })
        // a cancelled call stops at once
        assertTrue(checker.checkSentences(listOf(text), "en_US", 5) { true }.single().isEmpty())
    }

    @Test
    fun keyNeighboursComeFromTheLayout() {
        val nb = SpellResources.neighboursOf(SwipeTestSupport.repo.get("en_qwerty"))
        assertTrue(nb.areNeighbours('q', 'w'))
        assertTrue(nb.areNeighbours('s', 'd'))
        assertTrue(!nb.areNeighbours('q', 'p'))
    }

    @Test
    fun whatItCostsOnTheJvm() {
        // the numbers in docs/SPELLCHECK.md: a cold first check reads the dictionary, then each sentence is a few lookups
        keyboard.release()
        val rt = Runtime.getRuntime()
        fun used(): Long {
            repeat(3) { System.gc() }
            return rt.totalMemory() - rt.freeMemory()
        }
        val before = used()
        val t0 = System.nanoTime()
        sentence("The quick brown fox jumps over the lazy dog")
        val coldMs = (System.nanoTime() - t0) / 1e6
        val held = used() - before
        val texts = listOf(
            "I recieve teh mail evrey morning before brekfast.",
            "This sentence has no mistakes at all in it.",
            "Definately one of the most beautifull places I have seen.",
        )
        repeat(20) { checker.checkSentences(texts, "en_US", 5) }
        val n = 200
        val cpu = java.lang.management.ManagementFactory.getThreadMXBean()
        val c1 = cpu.currentThreadCpuTime
        val t1 = System.nanoTime()
        repeat(n) { checker.checkSentences(texts, "en_US", 5) }
        val perSentenceMs = (System.nanoTime() - t1) / 1e6 / (n * texts.size)
        // one request of the three sentences, as an app sends a paragraph: CPU time on the calling thread
        val cpuPerRequestMs = (cpu.currentThreadCpuTime - c1) / 1e6 / n
        // word by word, as an app asks while the user types: one word per request
        val words = listOf("recieve", "mail", "evrey", "morning", "brekfast", "places")
        repeat(50) { for (w in words) checker.checkWords(listOf(w), "en_US", 5, sequential = false) }
        val c2 = cpu.currentThreadCpuTime
        repeat(n) { for (w in words) checker.checkWords(listOf(w), "en_US", 5, sequential = false) }
        val cpuPerWordMs = (cpu.currentThreadCpuTime - c2) / 1e6 / (n * words.size)
        println(
            "spell check cost: cold first check %.1f ms, dictionary held %d KB, warm %.3f ms per sentence, CPU %.3f ms per request of 3 sentences, %.3f ms per single-word request"
                .format(coldMs, held / 1024, perSentenceMs, cpuPerRequestMs, cpuPerWordMs),
        )
        assertEquals(0, learnedAsked, "the setting off: learned words never asked about")
        assertTrue(perSentenceMs < 200.0, "a sentence takes $perSentenceMs ms")
        resources.release()
    }

    // ---- Android's form, through the session ----

    private fun session(isPrivate: Boolean = false, unlocked: Boolean = true): KaonSpellSession {
        privateField = isPrivate
        val s = KaonSpellSession(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            make = { checker to resources },
            unlocked = { unlocked },
        )
        s.onCreate() // no Android session behind it: no locale, so each word's first switched-on language
        return s
    }

    @Test
    fun theSessionAnswersSentencesWithOffsetsAttributesAndTheAppsCookie() {
        val s = session()
        val text = "I realy like it"
        val out = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo(text, 7, 42)), 5)
        assertEquals(1, out.size)
        val info = out[0]
        val i = (0 until info.suggestionsCount).single { info.getOffsetAt(it) == text.indexOf("realy") }
        assertEquals(5, info.getLengthAt(i))
        val typo = info.getSuggestionsInfoAt(i)
        assertTrue(typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0)
        assertTrue(typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY == 0)
        assertTrue((0 until typo.suggestionsCount).map { typo.getSuggestionAt(it) }.contains("really"))
        assertEquals(7, typo.cookie)
        assertEquals(42, typo.sequence)
        val like = info.getSuggestionsInfoAt((0 until info.suggestionsCount).single { info.getOffsetAt(it) == text.indexOf("like") })
        assertEquals(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, like.suggestionsAttributes)
        assertEquals(0, like.suggestionsCount)
    }

    @Test
    fun theSessionAnswersWordsOneByOne() {
        val s = session()
        val out = s.onGetSuggestionsMultiple(arrayOf(TextInfo("teh", 1, 1), TextInfo("house", 1, 2), TextInfo("https://x.y", 1, 3)), 3, true)
        assertEquals(3, out.size)
        assertTrue(out[0].suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS != 0)
        assertEquals("the", out[0].getSuggestionAt(0))
        assertEquals(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, out[1].suggestionsAttributes)
        assertEquals(0, out[2].suggestionsAttributes, "a link is neither a typo nor a word")
        assertEquals(2, out[1].sequence)
        assertEquals(SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS, s.onGetSuggestions(TextInfo("teh"), 3).suggestionsAttributes)
    }

    @Test
    fun aPasswordOrIncognitoFieldGetsEmptyAnswersFromTheSession() {
        val s = session(isPrivate = true)
        val sentences = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("This is a smple sentence", 3, 4)), 5)
        assertEquals(1, sentences.size, "one answer per text, as Android expects")
        assertEquals(0, sentences[0].suggestionsCount, "and nothing in it")
        val words = s.onGetSuggestionsMultiple(arrayOf(TextInfo("smple", 3, 5)), 5, false)
        assertEquals(0, words[0].suggestionsAttributes)
        assertEquals(0, words[0].suggestionsCount)
    }

    @Test
    fun beforeTheFirstUnlockTheSessionReadsNothingAndAnswersNothing() {
        val s = session(unlocked = false)
        val out = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("This is a smple sentence")), 5)
        assertEquals(0, out[0].suggestionsCount)
        assertEquals(0, resources.ownCount())
    }

    @Test
    fun aFailureGivesNoAnswerInsteadOfACrash() {
        val broken = object : SpellLexicons {
            override fun enabledLanguages() = listOf("en")
            override fun lexicon(plan: SpellLanguages.Plan): SpellLexicon = throw IllegalStateException("boom")
        }
        val s = KaonSpellSession(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            make = { KaonSpellChecker(broken, isPrivate = { false }) to null },
            unlocked = { true },
        )
        s.onCreate()
        val out = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("smple")), 5)
        assertEquals(0, out[0].suggestionsCount)
        assertEquals(0, s.onGetSuggestionsMultiple(arrayOf(TextInfo("smple")), 5, false)[0].suggestionsAttributes)
    }
}
