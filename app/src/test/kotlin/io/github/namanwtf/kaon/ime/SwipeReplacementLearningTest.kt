package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A swiped word the user replaces from the bar was not meant: what learning it changed goes back exactly, through the real
 * typing logic, provider and user dictionary.
 */
class SwipeReplacementLearningTest {
    private val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    private val store = PredictionTestSupport.store()
    private val provider = KdicSuggestionProvider(dictionaries, store)
    private val editor = FakeTextEditor()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }) { 1_000_000L }

    init {
        assertNotNull(dictionaries.get("en_qwerty"))
        logic.languageId = "en_qwerty"
        logic.config.autoCorrect = false // the made-up words stay as typed
        logic.startInput(editor, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private val user get() = store.dictionaryNow("en")

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    @Test
    fun aPairTypedOnceStaysPendingWhenTheSwipeThatCompletedItIsReplaced() {
        type("going too going ") // "going too" seen once: pending, not kept
        assertTrue(user.followersOf("going").none { it.first == "too" })
        logic.onSwipeWords(listOf("too", "to")) // the swipe's second sighting would keep it
        assertEquals(listOf("too"), user.followersOf("going").map { it.first })
        logic.onCandidate(1)
        assertEquals("going too going to ", editor.text.toString())
        assertTrue(user.followersOf("going").none { it.first == "too" }, "the swipe's sighting is taken back: ${user.followersOf("going")}")
        // the one sighting the user typed is still pending: one more makes the pair
        type("going too ")
        assertEquals(listOf("too"), user.followersOf("going").map { it.first })
    }

    @Test
    fun aLearnedWordGoesBackToWhatItWasBeforeTheWrongSwipe() {
        type("zorblax quibble zorblax ") // "zorblax" learned (typed twice), never picked or swiped
        fun mine() = String(user.serialize()).lines().filter { "zorblax" in it && "zebra" !in it }
        val before = mine()
        logic.onSwipeWords(listOf("zorblax", "zebra"))
        assertTrue(mine() != before, "the swipe was learned")
        logic.onCandidate(1)
        // all of it goes back: its weight and use, and it is not a word the user confirmed by swiping it
        assertEquals(before, mine())
        assertTrue(user.retractSighting("zorblax", name = false), "a sighting of an unconfirmed word can still be taken back")
    }

    @Test
    fun theSwipedWordItselfTappedInTheBarChangesNothing() {
        type("so ")
        logic.onSwipeWords(listOf("hello", "hells"))
        val learned = String(user.serialize())
        logic.onCandidate(0)
        assertEquals("so hello ", editor.text.toString())
        assertEquals(learned, String(user.serialize()))
    }

    @Test
    fun nothingIsTakenBackOnceAnotherWordWasCommitted() {
        user.learnBigram("going", "too", true, true)
        provider.onSwipeWordCommitted("too", "going", "en_qwerty")
        provider.onWordCommitted("far", "too", "en_qwerty") // typed after the swipe: the swipe can no longer be replaced
        val learned = String(user.serialize())
        provider.onSwipeWordReplaced("too", "going", "en_qwerty")
        assertEquals(learned, String(user.serialize()))
        assertEquals(listOf("too"), user.followersOf("going").map { it.first })
    }
}
