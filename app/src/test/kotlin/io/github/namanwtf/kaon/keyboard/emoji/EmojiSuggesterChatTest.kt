package io.github.namanwtf.kaon.keyboard.emoji

import java.io.InputStreamReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The default rules of the emoji suggestions (phrases, chat words, topics, the light back-off), on the real English data. */
class EmojiSuggesterChatTest {
    private val list = EmojiTestSupport.realList()
    private val index = EmojiTestSupport.realIndex(list)
    private val chat = EmojiTestSupport.file("chat_en.txt").inputStream().use {
        EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size)
    } ?: error("chat_en.txt does not fit emoji.txt")
    private var s = EmojiSuggester(index, chat)

    private fun text(i: Int) = list.entries[i].text

    /** The words before the cursor in the sentence, as the logic reports them. */
    private val sentence = ArrayList<String>()

    private fun now(word: String, completed: Boolean): List<String> {
        val n = s.update(word, completed, sentence.isEmpty(), ArrayList(sentence))
        return (0 until n).map { text(s.picks[it]) }
    }

    /** Types [word] letter by letter; returns what is shown at its last letter. */
    private fun typeWord(word: String): List<String> {
        var shown = emptyList<String>()
        for (i in 1..word.length) shown = now(word.substring(0, i), false)
        return shown
    }

    /** The space after [word]: what is shown then; the word joins the sentence. */
    private fun space(word: String): List<String> = now(word, true).also { sentence += word }

    /** Types a whole sentence word by word with spaces; returns what was shown at the last word's last letter. */
    private fun sentence(text: String): List<String> {
        val words = text.split(' ')
        for (w in words.dropLast(1)) { typeWord(w); space(w) }
        return typeWord(words.last())
    }

    private fun endSentence() {
        s.update("", false, false)
        sentence.clear()
    }

    private fun fresh() {
        s = EmojiSuggester(index, chat)
        sentence.clear()
    }

    @Test
    fun theOwnersPhrases() {
        val cases = linkedMapOf(
            "happy birthday" to "🎂", "happy bday" to "🎂", "hbd" to "🎂", "good night" to "😴", "gn" to "😴", "going to sleep" to "😴",
            "off to bed" to "😴", "good morning" to "☀️", "thank you so much" to "🙏", "i love you" to "❤️", "love you" to "❤️",
            "congratulations" to "🎉", "well done" to "👏", "miss you" to "🥺", "on my way" to "🚗", "omw" to "🚗", "see you soon" to "👋",
            "get well soon" to "🤒", "so sad" to "😢", "so funny" to "😂", "lets eat" to "🍽️", "hungry" to "🍽️", "merry christmas" to "🎄",
            "happy new year" to "🎆", "good luck" to "🍀", "im sorry" to "😔", "cheers" to "🍻",
        )
        for ((phrase, emoji) in cases) {
            fresh()
            val shown = sentence(phrase)
            val after = space(phrase.split(' ').last())
            assertEquals(emoji, shown.firstOrNull(), "while typing \"$phrase\"")
            assertEquals(emoji, after.firstOrNull(), "after \"$phrase\" and its space")
        }
    }

    @Test
    fun aPhraseBeatsTheEmojiOfItsWords() {
        assertEquals("😊", typeWord("happy").first())
        space("happy")
        assertEquals(listOf("🎂", "🎉"), typeWord("birthday"), "the cake, not the smile of happy")
        fresh()
        typeWord("so"); space("so")
        assertEquals("😴", typeWord("tired").first())
    }

    @Test
    fun aPhraseIsOfferedFromTheLetterTheDataAllowsAndTakingItFinishesTheWord() {
        typeWord("happy"); space("happy")
        assertEquals(emptyList(), typeWord("birt"), "birth is a word of its own, and so are the words it begins")
        assertEquals("🎂", typeWord("birthd").firstOrNull(), "p6: only birthday begins like this")
        assertEquals("birthday", s.completion())
        assertEquals("🎂", typeWord("birthday").firstOrNull())
        assertNull(s.completion(), "a whole word needs no completion")
        fresh()
        typeWord("good"); space("good")
        assertEquals(emptyList(), typeWord("nigh"), "night begins nightmare and nightly too: only the whole word")
        assertEquals("😴", typeWord("night").firstOrNull())
        assertNull(s.completion())
    }

    @Test
    fun aTypedWordThatIsAWordOfItsOwnIsNeverFinishedAsALongerOne() {
        // the last word of a phrase is offered early only where no common word, the typed letters included, begins like it
        val cases = listOf(
            "have a good week" to "weekend", "happy holiday" to "holidays", "safe travel" to "travels", "sweet dream" to "dreams",
            "just land" to "landed", "so hung" to "hungry", "happy thank" to "thanksgiving", "good after" to "afternoon",
            "merry christ" to "christmas",
        )
        for ((typed, longer) in cases) {
            fresh()
            val shown = sentence(typed)
            assertTrue(s.completion() == null, "\"$typed\" would become \"$longer\" (shown: $shown)")
        }
        // and the wrong emoji are not offered while those words are typed
        fresh(); assertTrue("🍽️" !in sentence("so hung"))
        fresh(); assertTrue("🦃" !in sentence("happy thank"))
        fresh(); assertTrue("☀️" !in sentence("good after"))
        fresh(); assertTrue("🎄" !in sentence("merry christ"))
        fresh(); assertTrue("🎄" in sentence("merry christm"), "from the letter that makes it christmas")
    }

    @Test
    fun aWordBeginningIsOfferedFromFourLettersWhenTheDataAllowsIt() {
        // the generator marks the shortest safe beginning; "sush" leads to sushi only ("pizz" could be pizzeria: none there)
        assertEquals(listOf("🍣"), typeWord("sush"))
        assertEquals("sushi", s.completion())
        fresh()
        assertEquals(emptyList(), typeWord("pizz"))
        fresh()
        assertEquals(emptyList(), typeWord("com"), "never a short beginning")
    }

    @Test
    fun theFirstWordOfASentenceMayUseABeginningToo() {
        assertTrue(sentence.isEmpty())
        assertEquals("🎂", typeWord("Birthd").firstOrNull(), "0.1.6 waited for the second word of a sentence")
    }

    @Test
    fun aWordThatBeginsAnotherCommonWordWaitsForItsSpace() {
        assertEquals(emptyList(), typeWord("late"), "could still be later")
        assertEquals(emptyList(), typeWord("later"))
        endSentence()
        fresh()
        typeWord("late")
        assertEquals("⏰", space("late").firstOrNull(), "after its space it is the word")
        fresh()
        assertEquals(emptyList(), typeWord("hi"), "could still be him")
        assertEquals("👋", space("hi").firstOrNull())
        fresh()
        assertEquals(listOf("❤️", "😍"), typeWord("love"), "lovely is much rarer than love: no wait")
    }

    @Test
    fun nothingAfterANegation() {
        assertEquals(emptyList(), sentence("i am not tired"))
        fresh()
        assertEquals(emptyList(), sentence("dont love it"))
        fresh()
        assertEquals(emptyList(), sentence("not so funny"))
        fresh()
        assertEquals("😩", sentence("i cant sleep").firstOrNull(), "a phrase that holds its negation is fine")
    }

    @Test
    fun aTopicStaysToTheEndOfTheSentenceAndNoFurther() {
        assertEquals("😴", sentence("so tired").first())
        space("tired")
        for (w in listOf("after", "the", "long")) {
            assertEquals("😴", typeWord(w).firstOrNull(), "still the topic at \"$w\"")
            space(w)
        }
        assertEquals(listOf("😴", "💼"), typeWord("work"), "a plain word with its own emoji has it beside the topic")
        space("work")
        assertEquals("😴", typeWord("again").firstOrNull())
        space("again")
        assertEquals("😂", sentence("lol").firstOrNull(), "a chat word or phrase replaces the topic")
        endSentence()
        assertEquals(emptyList(), typeWord("then"), "a new sentence has no topic")
    }

    @Test
    fun aTopicIsOnlyFiveWordsLong() {
        sentence("coffee"); space("coffee")
        for (w in listOf("a", "b1", "c1", "d1")) { typeWord(w); space(w) }
        assertEquals("☕", typeWord("e1").firstOrNull(), "five words on")
        space("e1")
        assertEquals(emptyList(), typeWord("f1"), "the topic is too far back")
    }

    @Test
    fun aTopicThatWasTakenIsNotOfferedAgain() {
        assertEquals("☕", sentence("coffee").first())
        s.chosen()
        space("coffee")
        assertEquals(emptyList(), typeWord("now"))
    }

    @Test
    fun eachWordHasOneOfferAndAnIgnoredOneIsNotRepeatedStraightAway() {
        val offers0 = s.offers
        typeWord("pizza"); space("pizza")
        assertEquals(offers0 + 1, s.offers, "one offer while typed and after its space")
        typeWord("and"); space("and")
        assertEquals(emptyList(), typeWord("pizza"), "the same word with the same emoji, ignored just before")
        space("pizza")
        assertEquals(listOf("❤️", "😍"), typeWord("love"), "another word right after is fine")
        space("love")
        assertEquals(listOf("🍕"), typeWord("pizza"), "once something else was offered in between, it may come again")
    }

    @Test
    fun anIgnoredOfferIsHeldBackForTheRestOfItsSentenceOnly() {
        typeWord("pizza"); space("pizza")
        typeWord("and"); space("and")
        assertEquals(emptyList(), typeWord("pizza"), "the same sentence")
        space("pizza")
        endSentence() // "." or the message was sent: no word at the cursor
        assertEquals(listOf("🍕"), typeWord("pizza"), "a new sentence may have it again")
        space("pizza")
        // also when the new sentence follows straight on, without a moment with no word
        sentence.clear()
        assertEquals(listOf("🍕"), typeWord("pizza"), "the first word of a new sentence")
    }

    @Test
    fun aWordTheSpaceAutoCorrectedKeepsItsOffer() {
        typeWord("happy"); space("happy")
        assertEquals("🎂", typeWord("birthd").firstOrNull())
        assertEquals(emptyList(), typeWord("birthdy"), "a typo: nothing for it")
        // the space corrected it: the logic reports the corrected word, finished
        assertEquals("🎂", now("birthday", true).firstOrNull(), "the same word, not one whose offer was passed by")
    }

    @Test
    fun aRainCheckIsNotAboutRain() {
        assertEquals("🌧️", sentence("lets take a rain").firstOrNull(), "while it may still be rain")
        space("rain")
        assertEquals(emptyList(), typeWord("che"), "it may become a rain check: no rain topic")
        assertEquals(emptyList(), typeWord("check"))
        assertEquals(emptyList(), space("check"))
        assertEquals(emptyList(), typeWord("then"), "and rain is no topic of this sentence")
        endSentence()
        fresh()
        sentence("its raining"); space("raining")
        assertEquals("🌧️", typeWord("again").firstOrNull(), "real rain still is")
    }

    @Test
    fun xxIsAKissAlone() {
        typeWord("xx")
        assertEquals(listOf("😘"), space("xx"))
    }

    @Test
    fun noWordOfTheFieldIsKeptOnceThereIsNoWordOrTheFieldEnds() {
        sentence("so tired after the long work")
        assertTrue(!s.holdsNoWords)
        s.update("", false, false)
        assertTrue(s.holdsNoWords, "no word at the cursor (the field ended or was left)")
        sentence("happy birthd")
        s.reset()
        assertTrue(s.holdsNoWords, "a new field")
        s.fewer = true
        typeWord("pizza")
        s.update("", false, false)
        assertTrue(s.holdsNoWords, "with Fewer emoji suggestions too")
    }

    @Test
    fun theSameWordAfterAMomentWithNoWordKeepsItsOffer() {
        // a fold or rotation rebuilds the view: the logic says "no word", then the same word again
        typeWord("happy"); space("happy")
        typeWord("birthday")
        assertEquals("🎂", space("birthday").firstOrNull())
        s.update("", false, false)
        assertEquals("🎂", now("birthday", true).firstOrNull(), "the same offer, not one passed by")
        // a cancelled slide from delete gives back the letter its touch-down took: the word one keystroke earlier
        fresh()
        typeWord("so"); space("so")
        typeWord("pizza")
        now("pizz", false) // the touch-down's backspace
        s.update("", false, false) // the slide selects words
        assertEquals(listOf("🍕"), now("pizza", false), "the cancel brings the word back, and its offer")
    }

    @Test
    fun aTopicHeldBackStillLeavesTheWordItsOwnEmoji() {
        // the second "tired" is the same offer as the first, passed by: the topic is held back for the rest of the sentence
        assertEquals("😴", typeWord("tired").firstOrNull())
        space("tired")
        typeWord("and"); space("and")
        assertEquals(emptyList(), typeWord("tired"), "passed by just before")
        space("tired")
        typeWord("after"); space("after")
        assertEquals("💼", typeWord("work").firstOrNull(), "the briefcase alone, not nothing")
    }

    @Test
    fun inATopicSentenceOnlyTheWordsOwnEmojiFinishesTheWord() {
        val shown = sentence("so tired after the birthd")
        assertEquals(listOf("😴", "🎂"), shown)
        assertEquals("birthday", s.completion(1), "the cake is the word's own emoji: it finishes birthday")
        assertNull(s.completion(0), "the sleepy face is the topic's: the word stays as typed")
    }

    @Test
    fun aTakenOfferDoesNotStopTheSameOneLater() {
        typeWord("pizza")
        s.chosen()
        assertEquals(emptyList(), space("pizza"), "not again for the word it was taken for")
        endSentence()
        assertEquals(listOf("🍕"), typeWord("pizza"))
    }

    @Test
    fun fewerBringsBackTheOldRulesAndSwitchingStartsAfresh() {
        s.fewer = true
        assertEquals(emptyList(), typeWord("hbd"), "0.1.6 knew no chat words")
        space("hbd")
        endSentence()
        typeWord("happy"); space("happy")
        assertEquals(emptyList(), typeWord("birthday"), "never two words in a row")
        s.fewer = false
        sentence.clear()
        assertEquals("🎂", typeWord("hbd").firstOrNull())
    }

    @Test
    fun aKeystrokeAllocatesNothingWithPhrasesAndTopics() {
        val words = listOf("so", "tired", "after", "happy", "birthday", "going", "to", "sleep", "xylophone")
        val ctx = ArrayList<List<String>>()
        for (i in words.indices) ctx += words.subList(maxOf(0, i - 4), i).toList()
        fun typeAll() {
            for ((i, w) in words.withIndex()) {
                for (k in 1..w.length) s.update(w.substring(0, k).let { it }, false, i == 0, ctx[i])
                s.update(w, true, i == 0, ctx[i])
            }
            s.update("", false, false)
        }
        // the substrings are made before counting
        val states = ArrayList<Triple<String, Boolean, Int>>()
        for ((i, w) in words.withIndex()) {
            for (k in 1..w.length) states += Triple(w.substring(0, k), false, i)
            states += Triple(w, true, i)
        }
        repeat(500) { typeAll() }
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = bean.getThreadAllocatedBytes(Thread.currentThread().id)
        repeat(5_000) {
            for (k in 0 until states.size) { // (an index loop: an iterator would be the test's own allocation)
                val (w, done, i) = states[k]
                s.update(w, done, i == 0, ctx[i])
            }
            s.update("", false, false)
        }
        val used = bean.getThreadAllocatedBytes(Thread.currentThread().id) - before
        assertTrue(used < 64 * 1024, "allocated $used bytes over ${5_000 * states.size} keystrokes")
    }
}
