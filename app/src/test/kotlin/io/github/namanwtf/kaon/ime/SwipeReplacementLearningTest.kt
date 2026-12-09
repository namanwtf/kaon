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
        type("zorblax quibble zorblax so ") // "zorblax" learned, never swiped
        logic.onSwipeWords(listOf("zorblax", "zebra")) // its use, "so zorblax" seen once (pending), confirmed
        val learned = String(user.serialize())
        logic.onCandidate(0)
        assertEquals("zorblax quibble zorblax so zorblax ", editor.text.toString())
        assertEquals(learned, String(user.serialize()), "not taken back")
        assertTrue(user.followersOf("so").isEmpty(), "not learned a second time: the pair is still seen once")
        user.learnBigram("so", "zorblax", true, true)
        assertEquals(listOf("zorblax"), user.followersOf("so").map { it.first }, "the swipe's sighting is still counted")
    }

    @Test
    fun aFileReadAfterTheSwipeIsNeverUndoneOrLost() {
        val dir = PredictionTestSupport.tempDir()
        val s1 = PredictionTestSupport.store(dir)
        repeat(5) { s1.dictionary("en").learnTypedWord("zorblax", false) }
        s1.changed("en")
        s1.saveNow()
        // a new start: the language's file is not read yet when the swipe comes
        val scheduler = PredictionTestSupport.ManualScheduler()
        val s2 = PredictionTestSupport.store(dir, scheduler)
        val p2 = KdicSuggestionProvider(dictionaries, s2)
        p2.onSwipeWordCommitted("zorblax", "the", "en_qwerty")
        scheduler.runQueued() // the file is read and merged in
        assertTrue(s2.dictionaryNow("en").isLearnedWord("zorblax"))
        p2.onSwipeWordReplaced("zorblax", "the", "en_qwerty")
        assertTrue(s2.dictionaryNow("en").isLearnedWord("zorblax"), "the merged word is kept")
        s2.saveNow()
        assertTrue(PredictionTestSupport.store(dir).dictionary("en").isLearnedWord("zorblax"), "and saved")
    }

    @Test
    fun aWordForgottenOrClearedAfterTheSwipeIsNotBroughtBack() {
        type("zorblax quibble zorblax so ")
        logic.onSwipeWords(listOf("zorblax", "zebra"))
        assertTrue(store.forgetLearnedWord("en", "zorblax", now = true))
        logic.onCandidate(1)
        assertFalse(user.isLearnedWord("zorblax"), "forgotten stays forgotten")
        type("zorblax quibble zorblax so ")
        logic.onSwipeWords(listOf("zorblax", "zebra"))
        store.clearAll()
        logic.onCandidate(1)
        assertFalse(user.isLearnedWord("zorblax"), "cleared stays cleared")
        assertEquals(0, user.wordCount)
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
