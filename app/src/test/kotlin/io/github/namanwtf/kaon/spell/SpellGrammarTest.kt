package io.github.namanwtf.kaon.spell

import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The spell checker's sentence checks ("Fix it's/its-like pairs by the sentence", "Light grammar fixes"): a mistake is marked
 * as grammar with what should stand there, a small word typed twice is one mark over both, a typo stays a typo, English
 * only, never in a private field, and nothing learned is read for them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellGrammarTest {
    private var learnedAsked = 0
    private var pairs = true
    private var grammar = true
    private var layouts = listOf("en_qwerty")
    private var acceptLearned = false
    private var privateField = false

    private val resources = SpellResources(
        keyboard = KdicDictionaries(PredictionTestSupport.source),
        learnedWord = { _, w -> learnedAsked++; w == "kaonish" },
        settings = { SpellResources.Settings(layouts, acceptLearned, pairs, grammar) },
        layouts = SwipeTestSupport.repo,
    )
    private val checker = KaonSpellChecker(resources, isPrivate = { privateField }, grammarShown = true)

    private fun marks(text: String, locale: String = "en_US"): List<String> =
        checker.checkSentences(listOf(text), locale, 5).single()
            .filter { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR }
            .map { "${text.substring(it.start, it.start + it.length)} -> ${it.answer.suggestions.single()}" }

    @Test
    fun aMistakeIsMarkedAsGrammarWithWhatShouldStandThere() {
        assertEquals(listOf("a -> an"), marks("I ate a apple."))
        assertEquals(listOf("the the -> the"), marks("I went to the the store"))
        assertEquals(listOf("of -> have"), marks("I should of known"))
        assertEquals(listOf("alot -> a lot"), marks("There are alot of people"))
        assertEquals(listOf("i -> I"), marks("then i left"))
        assertEquals(listOf("were -> we're"), marks("I think were late"))
        assertEquals(listOf("then -> than"), marks("It is better then nothing"))
        assertEquals(listOf("your -> you're"), marks("your welcome"))
        val placed = checker.checkSentences(listOf("I ate a apple."), "en_US", 5).single()
        val a = placed.single { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR }
        assertEquals(6, a.start)
        assertEquals(1, a.length)
        assertTrue(a.answer.recommended)
        // the words around keep their answers
        assertEquals(KaonSpellChecker.Verdict.KNOWN, placed.single { it.start == 8 }.answer.verdict)
    }

    @Test
    fun rightSentencesTyposAndOtherLanguagesGetNoGrammarMark() {
        for (s in listOf("I ate an apple.", "We waited an hour", "a university", "Is this a FBI thing", "that that is fine", "you were right", "oh well")) {
            assertEquals(emptyList(), marks(s), s)
        }
        // a typo stays a typo
        val placed = checker.checkSentences(listOf("I went to teh teh store"), "en_US", 5).single()
        assertTrue(placed.none { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR })
        assertTrue(placed.count { it.answer.verdict == KaonSpellChecker.Verdict.TYPO } == 2)
        // French: nothing
        layouts = listOf("en_qwerty", "fr_azerty")
        assertEquals(emptyList(), marks("Je pense que le le chat", "fr_FR"))
    }

    @Test
    fun eachSettingTurnsOnItsOwnChecks() {
        pairs = false
        assertEquals(listOf("a -> an"), marks("I think were eating a apple"))
        pairs = true
        grammar = false
        assertEquals(listOf("were -> we're"), marks("I think were eating a apple"))
        pairs = false
        assertEquals(emptyList(), marks("I think were eating a apple"))
    }

    @Test
    fun aPrivateFieldGetsNothingAndNothingLearnedIsRead() {
        privateField = true
        assertEquals(emptyList(), checker.checkSentences(listOf("I ate a apple."), "en_US", 5).single())
        privateField = false
        learnedAsked = 0
        marks("I ate a apple and the the kaonish")
        assertEquals(0, learnedAsked, "the setting off: learned words never asked about")
        // with learned words accepted they are asked about for the spelling, but a learned word is never judged as grammar
        acceptLearned = true
        assertEquals(emptyList(), marks("I saw a kaonish"))
    }

    @Test
    fun androidGetsAGrammarAttributeAndTheFix() {
        val info = KaonSpellSession.info(KaonSpellChecker.Answer(KaonSpellChecker.Verdict.GRAMMAR, listOf("an"), true), TextInfo("a", 3, 9))
        assertEquals(SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS, info.suggestionsAttributes)
        assertEquals(1, info.suggestionsCount)
        assertEquals("an", info.getSuggestionAt(0))
        assertEquals(3, info.cookie)
        assertEquals(9, info.sequence)
    }

    @Test
    fun beforeAndroid12NoSentenceCheckIsMade() {
        val old = KaonSpellChecker(resources, isPrivate = { false }, grammarShown = false)
        val placed = old.checkSentences(listOf("I ate a apple. I should of known"), "en_US", 5).single()
        assertTrue(placed.none { it.answer.verdict == KaonSpellChecker.Verdict.GRAMMAR })
    }

    @Test
    fun theChecksCostLittle() {
        val texts = listOf("I think were going to the the store and buy a apple", "It is better then nothing, I should of known", "your welcome lol")
        val off = KaonSpellChecker(resources, isPrivate = { false }, grammarShown = false)
        repeat(30) { checker.checkSentences(texts, "en_US", 5); off.checkSentences(texts, "en_US", 5) }
        fun ms(c: KaonSpellChecker): Double {
            val n = 200
            val t0 = System.nanoTime()
            repeat(n) { c.checkSentences(texts, "en_US", 5) }
            return (System.nanoTime() - t0) / 1e6 / n
        }
        val a = ms(off)
        val b = ms(checker)
        println("spell sentence checks: a request of three sentences %.3f ms without, %.3f ms with".format(a, b))
        assertTrue(b < 50.0, "a request takes $b ms")
    }
}
