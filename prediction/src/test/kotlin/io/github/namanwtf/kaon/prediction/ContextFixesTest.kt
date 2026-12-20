package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * "Fix it's/its-like pairs by the sentence" ([ContextPairs]) and "Light grammar fixes" ([LightGrammar], [SentenceCheck])
 * with the shipped English dictionary: what each rule fixes, and the sentences it must leave alone (idioms, particles and
 * interjections, a comma between the words, words in capitals, other languages).
 */
class ContextFixesTest {
    private val en = TestDicts.load("en")
    private val isWord: (String) -> Boolean = { w -> en.contains(w.lowercase()) || en.contains(w) }

    /** [line] as the spell checker would mark it, with both checks on (or [pairs] / [grammar] only). */
    private fun fixed(line: String, pairs: Boolean = true, grammar: Boolean = true): String {
        val words = ContextFixesBench.words(line)
        return ContextFixesBench.apply(line, words, SentenceCheck.check(line, words, isWord, pairs, grammar))
    }

    @Test
    fun theWordBeforeAsksForOneWordOfAPair() {
        assertEquals("we're", ContextPairs.wanted("were", "think"))
        assertEquals("were", ContextPairs.wanted("we're", "you"))
        assertEquals("we'll", ContextPairs.wanted("well", "hope"))
        assertEquals("i'll", ContextPairs.wanted("ill", "think"))
        assertEquals("than", ContextPairs.wanted("then", "better"))
        assertEquals("then", ContextPairs.wanted("than", "and"))
        assertEquals("lose", ContextPairs.wanted("loose", "to"))
        assertEquals("effect", ContextPairs.wanted("affect", "the"))
        assertEquals("affect", ContextPairs.wanted("effect", "will"))
        // either case, either apostrophe, a mark after the word before
        assertEquals("we're", ContextPairs.wanted("Were", "Think"))
        assertEquals("i'd", ContextPairs.wanted("id", "think"))
        // nothing before, or a word that says nothing
        assertNull(ContextPairs.wanted("were", null))
        assertEquals("were", ContextPairs.wanted("were", "they"))
        assertNull(ContextPairs.wanted("were", "blue"))
        assertNull(ContextPairs.wanted("table", "the"))
    }

    @Test
    fun idiomsParticlesAndInterjectionsAreLeftAlone() {
        for (line in listOf(
            "when hell freezes over", "they mean well", "I feel so ill", "let it loose", "the screw is not loose",
            "people I know were there", "what she said were lies", "come on well done", "oh well", "Well, we tried", "as well",
            "the man who we're meeting", "it was ill advised", "she sells sea shell", "my id card", "until hell freezes",
            "I know were you live", "lol well ok", "hey, were you there", "we were late", "you were right", "they were here",
            "as well as", "very well then", "loose change", "a loose screw", "to lose weight", "I'd rather than", "more then ever",
            "when were you born", "they sure were fun", "he is probably ill", "if ill stay home", "hey were you there",
            "ok ill do it", "lol were late", "yeah well whatever", "oh well", "fine well go", "as we'll see", "ok than",
        )) {
            val out = fixed(line, grammar = false)
            if (line == "more then ever") assertEquals("more than ever", out, line) else assertEquals(line, out, line)
        }
    }

    @Test
    fun aContractionIsNeverTurnedIntoItsPlainWord() {
        for (line in listOf(
            "tell her I'll call", "I told her she'll love it", "I told her I'd come", "the email I'd sent", "the order I'd placed",
            "the ticket I'd booked", "Look I'll do it", "it seems I'll have to wait", "I feel I'll regret it",
            "all I know is I'll be there", "the thing is he'll never listen", "I have a feeling we'll win", "once it's done we'll go",
            "she was so ill", "the egg shell", "your user id", "very well done",
        )) assertEquals(line, fixed(line), line)
        for (w in listOf("i'll", "she'll", "he'll", "we'll", "i'd")) {
            for (prev in listOf("her", "is", "look", "feel", "seems", "feeling", "done", "email", "ticket", "the", "very", "was")) {
                val plain = ContextPairs.pairOf(w)!!.other(w)
                assertNull(ContextPairs.wanted(w, prev).takeIf { it == plain }, "$prev $w")
            }
        }
        // "her" is an object as often as a possessive: "made her lose weight"
        assertEquals("It made her lose weight.", fixed("It made her lose weight."))
        assertEquals("I kinda lose track of time", fixed("I kinda lose track of time"))
        assertEquals(listOf("lose", "loose"), ContextPairs.reorder(listOf("lose", "loose"), "her"))
        assertEquals(listOf("I'll", "ill"), ContextPairs.reorder(listOf("I'll", "ill"), "her"))
        // the plain word still becomes the contraction where the sentence asks for it
        assertEquals("I think I'll go", fixed("I think ill go"))
        assertEquals(listOf("we'll", "well"), ContextPairs.reorder(listOf("well", "we'll"), "hope"))
    }

    @Test
    fun theWordAfterCanSayThePlainWordWasMeant() {
        for (line in listOf(
            "because well idk", "don't think ill of me", "do you think hell exists", "I know shell scripting", "if shell fails",
            "if id is null", "a lose-lose situation",
            // the second review
            "it's definitely well worth it", "it's probably well worth the money", "the method is now well known",
            "the brand is now well established", "if well maintained it lasts for years", "when well rested I work much better",
            "so hell yeah", "it was probably hell", "and then hell broke loose", "my laces are always loose",
            "I mean were you even there?",
        )) assertEquals(line, fixed(line), line)
        // by the word before alone too (a swipe, the bar)
        for ((w, prev) in listOf(
            "well" to "definitely", "well" to "probably", "well" to "now", "well" to "if", "well" to "when", "well" to "once",
            "well" to "until", "well" to "sure", "hell" to "so", "hell" to "then", "hell" to "probably", "loose" to "always",
            "were" to "mean",
        )) assertNull(ContextPairs.wanted(w, prev), "$prev $w")
        // the will contraction is still marked before a verb, and "we'll need" is a verb
        assertEquals("I hope we'll need less", fixed("I hope well need less"))
        assertEquals("I think we'll win", fixed("I think well win"))
        assertEquals("I think I'll call", fixed("I think ill call"))
        assertEquals("I guess I'd say yes", fixed("I guess id say yes"))
    }

    @Test
    fun aCommaOrAMarkCutsTheSentence() {
        assertEquals("I think, were going", fixed("I think, were going"))
        assertEquals("I think we're going", fixed("I think were going"))
        assertEquals("I hope. Well then", fixed("I hope. Well then"))
        assertEquals("better, then", fixed("better, then"))
    }

    @Test
    fun aSwipeOfAPairTheStrokeCannotTellApartIsReordered() {
        assertEquals(listOf("lose", "loose", "love"), ContextPairs.reorder(listOf("loose", "lose", "love"), "to"))
        assertEquals(listOf("loose", "lose", "love"), ContextPairs.reorder(listOf("loose", "lose", "love"), "is"))
        assertEquals(listOf("we're", "were", "wee"), ContextPairs.reorder(listOf("were", "we're", "wee"), "think"))
        // the decoder did not find the other word, or nothing asks for it
        val words = listOf("were", "wee", "wire")
        assertSame(words, ContextPairs.reorder(words, "think"))
        val asked = listOf("were", "we're")
        assertSame(asked, ContextPairs.reorder(asked, null))
        // then/than and affect/effect look different to a stroke: never reordered
        val then = listOf("then", "than")
        assertSame(then, ContextPairs.reorder(then, "better"))
    }

    @Test
    fun theArticleFollowsTheSoundOfTheNextWord() {
        for ((w, vowel) in listOf(
            "apple" to true, "hour" to true, "honest" to true, "umbrella" to true, "idea" to true, "orange" to true,
            "car" to false, "university" to false, "one" to false, "euro" to false, "user" to false, "unicorn" to false,
            "uniform" to false, "useful" to false, "ukulele" to false,
        )) assertEquals(vowel, LightGrammar.vowelSound(w), w)
        // capitals, letters, numbers and words in "h" or "x" are not judged
        for (w in listOf("FBI", "MRI", "x", "8", "house", "hotel", "herb", "xylophone", "historic")) assertNull(LightGrammar.vowelSound(w), w)
        assertEquals("I ate an apple.", fixed("I ate a apple."))
        assertEquals("We waited an hour", fixed("We waited a hour"))
        assertEquals("It was a great day.", fixed("It was an great day."))
        assertEquals("a university", fixed("an university"))
        assertEquals("An apple a day", fixed("A apple a day"))
        for (line in listOf(
            "Is this a FBI thing", "plan a or b", "vitamin a", "a one-time thing", "an hotel", "a historic day", "Plan A is fine",
            "an MRI scan", "a asdfgh", "a, apple", "a uh apple",
        )) assertEquals(line, fixed(line), line)
    }

    @Test
    fun smallWordsTypedTwiceBecomeOne() {
        assertEquals("I went to the store", fixed("I went to the the store"))
        assertEquals("We went to a party.", fixed("We went to a a party."))
        assertEquals("The cat", fixed("The the cat"))
        for (line in listOf("that that is fine", "had had enough", "the, the", "in in-house", "well-the the", "the theme")) {
            assertEquals(line, fixed(line), line)
        }
    }

    @Test
    fun ofAfterAModalIsHave() {
        assertEquals("I should have known", fixed("I should have known"))
        assertEquals("I should have known", fixed("I should of known"))
        assertEquals("You could have told me!", fixed("You could of told me!"))
        assertEquals("I could of course", fixed("I could of course"))
        assertEquals("the smell of it", fixed("the smell of it"))
        assertTrue(LightGrammar.haveAfter("Would"))
        assertFalse(LightGrammar.haveAfter(null))
        assertFalse(LightGrammar.haveAfter("most"))
    }

    @Test
    fun theSmallIAndALot() {
        assertEquals("I think so", fixed("i think so"))
        assertEquals("Then I left.", fixed("Then i left."))
        assertEquals("I'm here", fixed("i'm here"))
        for (line in listOf("for i in range", "int i = 0", "part i", "see i)", "the letter i is")) assertEquals(line, fixed(line), line)
        assertEquals("There are a lot of people", fixed("There are alot of people"))
        assertEquals("A lot of them", fixed("Alot of them"))
        assertEquals("ALOT", fixed("ALOT"))
    }

    @Test
    fun thePairsTheNextWordTells() {
        assertEquals("you're welcome", fixed("your welcome"))
        assertEquals("You're the best", fixed("Your the best"))
        assertEquals("your welcome pack", fixed("your welcome pack"))
        assertEquals("there is a problem", fixed("their is a problem"))
        assertEquals("They're gonna win", fixed("Their gonna win"))
        assertEquals("Me too!", fixed("Me to!"))
        assertEquals("I love you too", fixed("I love you to"))
        for (line in listOf("your car", "their car is red", "give it to me to keep", "you to go", "talk to you tomorrow")) {
            assertEquals(line, fixed(line), line)
        }
    }

    @Test
    fun compoundsAndCommonRightSentencesAreLeftAlone() {
        for (line in listOf(
            "Do you want me to?", "I told you to.", "I'll do it if you want me to.", "Yes, me to", "their so-called experts",
            "your so-called friend", "bring your A-game", "their really cute dog", "your really old phone", "their always late bus",
            "turn it on on Monday", "plug it in in the kitchen", "paste a url here", "a uk number", "a ufo sighting", "an MRI scan",
            "a mri", "a usb stick",
        )) assertEquals(line, fixed(line), line)
        assertEquals("Me too!", fixed("Me to!"))
        assertEquals("I miss you too", fixed("I miss you to"))
        assertEquals("They're so cute", fixed("Their so cute"))
        for (w in listOf("url", "uk", "ufo", "usb", "mri", "html")) assertNull(LightGrammar.vowelSound(w), w)
    }

    @Test
    fun eachSwitchOnlyTurnsOnItsOwnRules() {
        assertEquals("I think we're going to the the store", fixed("I think were going to the the store", grammar = false))
        assertEquals("I think were going to the store", fixed("I think were going to the the store", pairs = false))
        assertEquals("I think were going to the the store", fixed("I think were going to the the store", pairs = false, grammar = false))
        assertTrue(SentenceCheck.check("a apple", ContextFixesBench.words("a apple"), isWord, pairs = false, grammar = false).isEmpty())
    }

    @Test
    fun theCaseOfTheWordIsKept() {
        assertEquals("ill", SentenceCheck.sameCase("I'll", "ill"))
        assertEquals("I'll", SentenceCheck.sameCase("ill", "I'll"))
        assertEquals("You're", SentenceCheck.sameCase("Your", "you're"))
        assertEquals("than", SentenceCheck.sameCase("then", "than"))
    }

    @Test
    fun englishOnly() {
        assertTrue(ContextPairs.applies("en"))
        assertFalse(ContextPairs.applies("fr"))
        assertFalse(ContextPairs.applies("hi_latn"))
    }
    /** The strict rule (the keyboard putting a swiped word back): fixed lists only, and not where a right contraction goes on. */
    @Test
    fun theStrictRuleLeavesRightContractionsAlone() {
        assertTrue(SentenceCheck.contractionRuledOutStrictly("i'll", "of"))
        assertTrue(SentenceCheck.contractionRuledOutStrictly("he'll", "exists"))
        assertTrue(SentenceCheck.contractionRuledOutStrictly("he'll", "yeah"))
        assertTrue(SentenceCheck.contractionRuledOutStrictly("he'll", "broke"))
        assertTrue(SentenceCheck.contractionRuledOutStrictly("we're", "is"))
        // a "be" contraction takes "of", "and", "or"; a will contraction does not
        for (n in listOf("of", "and", "or")) {
            assertFalse(SentenceCheck.contractionRuledOutStrictly("we're", n), n)
            assertFalse(SentenceCheck.contractionRuledOutStrictly("you're", n), n)
            assertFalse(SentenceCheck.contractionRuledOutStrictly("they're", n), n)
        }
        assertTrue(SentenceCheck.contractionRuledOutStrictly("i'll", "and"))
        // "he'll no longer", "he'll no doubt": "hell no" needs the sentence's end, which comes after the word is judged
        assertFalse(SentenceCheck.contractionRuledOutStrictly("he'll", "no"))
        assertFalse(SentenceCheck.contractionRuledOutStrictly("he'll", "yes"))
        assertFalse(SentenceCheck.contractionRuledOutStrictly("i'll", "bring"))
        assertFalse(SentenceCheck.contractionRuledOutStrictly("ill", "of"))
    }
}
