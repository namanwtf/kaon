package io.github.namanwtf.kaon.gesture

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeWordSource
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The decisions of the gesture wiring that need no view: which gestures a field allows, where words and symbols come from. */
class GesturePureTest {

    private val prefs = KaonPrefs(FakeSharedPreferences())

    private fun profile(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) =
        InputProfile.from(inputType, imeOptions, null, 0)

    // ---- the switches and their defaults ----

    @Test
    fun theDefaultsHaveEveryGestureOnExceptTheOnesThatCanLoseText() {
        assertTrue(prefs.gestureFlickUp)
        assertTrue(prefs.gestureFlickUpHints)
        assertFalse(prefs.gestureSwipeLeftDelete, "a glide from a letter must not delete a word out of the box")
        assertTrue(prefs.gestureSwipeDownSymbols)
        assertTrue(prefs.gestureTrackpad)
        assertFalse(prefs.gestureTrackpadLongPress, "holding a key and dragging can collide with a hesitant swipe")
        assertTrue(prefs.gestureSwipeRightUndo, "on, but it only acts together with swipe left")
    }

    @Test
    fun savedValuesSurviveTheChangeOfDefaults() {
        // a user who switched swipe left on (or off) before the default changed keeps exactly that
        val fake = FakeSharedPreferences()
        fake.edit().putBoolean(KaonPrefs.Keys.GESTURE_SWIPE_LEFT_DELETE, true).putBoolean(KaonPrefs.Keys.GESTURE_SWIPE_RIGHT_UNDO, false).apply()
        val saved = KaonPrefs(fake)
        assertTrue(saved.gestureSwipeLeftDelete)
        assertFalse(saved.gestureSwipeRightUndo)
        val c = GestureConfig.from(saved, profile())
        assertTrue(c.swipeLeftDelete)
        assertFalse(c.swipeRightUndo)
    }

    @Test
    fun theFirstRunSwitchDoesNotTouchSwipeLeft() {
        io.github.namanwtf.kaon.ui.screens.setAllGestures(prefs, false)
        assertFalse(prefs.gestureFlickUp || prefs.gestureSwipeDownSymbols || prefs.gestureTrackpad)
        io.github.namanwtf.kaon.ui.screens.setAllGestures(prefs, true)
        assertTrue(prefs.gestureFlickUp && prefs.gestureSwipeDownSymbols && prefs.gestureTrackpad)
        assertFalse(prefs.gestureSwipeLeftDelete, "switching 'gestures' on at first run must not switch on deleting words")
        prefs.gestureSwipeLeftDelete = true
        io.github.namanwtf.kaon.ui.screens.setAllGestures(prefs, false)
        assertTrue(prefs.gestureSwipeLeftDelete, "and it does not switch off what the user chose")
    }

    @Test
    fun swipeRightUndoNeverActsWithoutSwipeLeft() {
        assertTrue(prefs.gestureSwipeRightUndo)
        assertFalse(prefs.gestureSwipeLeftDelete)
        GestureConfig.from(prefs, profile()).let { assertFalse(it.swipeLeftDelete); assertFalse(it.swipeRightUndo) }
        prefs.gestureSwipeLeftDelete = true
        GestureConfig.from(prefs, profile()).let { assertTrue(it.swipeLeftDelete); assertTrue(it.swipeRightUndo) }
    }

    @Test
    fun theNewKeysAreListedAndNamedConsistently() {
        for (key in listOf(KaonPrefs.Keys.GESTURE_FLICK_UP_HINTS, KaonPrefs.Keys.GESTURE_TRACKPAD_LONG_PRESS, KaonPrefs.Keys.GESTURE_SWIPE_RIGHT_UNDO)) {
            assertTrue(key in KaonPrefs.Keys.ALL, key)
            assertTrue(key.startsWith("gesture_"), key)
        }
        assertEquals(KaonPrefs.Keys.ALL.size, KaonPrefs.Keys.ALL.toSet().size)
    }

    @Test
    fun theNewSwitchesRoundTrip() {
        prefs.gestureFlickUpHints = false
        prefs.gestureTrackpadLongPress = true
        prefs.gestureSwipeRightUndo = true
        assertFalse(prefs.gestureFlickUpHints)
        assertTrue(prefs.gestureTrackpadLongPress)
        assertTrue(prefs.gestureSwipeRightUndo)
        prefs.resetAll()
        assertTrue(prefs.gestureFlickUpHints)
    }

    @Test
    fun aPlainTextFieldGetsTheDefaultGestures() {
        val c = GestureConfig.from(prefs, profile())
        assertEquals(
            // 0.1.7: the slide from backspace is new and on by default (it did nothing before); 0.1.17: selecting with the
            // trackpad is new and on by default (a second finger during a drag typed its key before; "Select text with the
            // trackpad" off brings that back, see TrackpadSelectGestureTest)
            GestureConfig(flickUp = true, hints = true, flickDown = true, swipeLeftDelete = false, spaceTrackpad = true, deleteSlide = true, trackpadSelect = true),
            c,
        )
    }

    @Test
    fun theBackspaceSlideFollowsItsOwnSwitchOnly() {
        prefs.gestureBackspaceSlide = false
        val off = GestureConfig.from(prefs, profile())
        assertFalse(off.deleteSlide)
        assertEquals(GestureConfig.from(prefs.also { it.gestureBackspaceSlide = true }, profile()).copy(deleteSlide = false), off)
        prefs.resetAll()
        // in a password field too (by character there); never in a number or phone pad
        assertTrue(GestureConfig.from(prefs, profile(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)).deleteSlide)
        assertFalse(GestureConfig.from(prefs, profile(android.text.InputType.TYPE_CLASS_NUMBER)).deleteSlide)
    }

    @Test
    fun theBackspaceSlideStepsByCharacterOnlyInAPasswordField() {
        val pw = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertTrue(GestureConfig.from(prefs, profile(pw)).deleteSlideByCharacter)
        assertFalse(GestureConfig.from(prefs, profile()).deleteSlideByCharacter)
        // its steps follow the gesture sensitivity, as the other gestures do
        prefs.gestureSensitivity = "firm"
        assertEquals(io.github.namanwtf.kaon.gestures.GestureSensitivity.FIRM, GestureConfig.from(prefs, profile()).sensitivity)
    }

    @Test
    fun eachSwitchTurnsOffExactlyItsGesture() {
        prefs.gestureFlickUp = false
        assertEquals(false to false, GestureConfig.from(prefs, profile()).let { it.flickUp to it.hints })
        prefs.resetAll()
        prefs.gestureSwipeLeftDelete = true
        assertTrue(GestureConfig.from(prefs, profile()).swipeLeftDelete)
        prefs.gestureSwipeLeftDelete = false
        assertFalse(GestureConfig.from(prefs, profile()).swipeLeftDelete)
        assertTrue(GestureConfig.from(prefs, profile()).flickUp)
        prefs.resetAll()
        prefs.gestureSwipeDownSymbols = false
        assertFalse(GestureConfig.from(prefs, profile()).flickDown)
        prefs.resetAll()
        prefs.gestureTrackpad = false
        assertFalse(GestureConfig.from(prefs, profile()).spaceTrackpad)
        prefs.resetAll()
        prefs.gestureFlickUpHints = false
        GestureConfig.from(prefs, profile()).let { assertTrue(it.flickUp); assertFalse(it.hints) }
    }

    @Test
    fun theOptionalGesturesFollowTheirOwnSwitches() {
        prefs.gestureSwipeLeftDelete = true
        prefs.gestureSwipeRightUndo = true
        prefs.gestureTrackpadLongPress = true
        val c = GestureConfig.from(prefs, profile())
        assertTrue(c.swipeRightUndo)
        assertTrue(c.longPressTrackpad)
    }

    @Test
    fun noPredictionsInPasswordIncognitoOrNoSuggestionFields() {
        val fields = mapOf(
            "password" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "visible password" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            "web password" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            "incognito" to profile(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
            "no suggestions" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
            "email" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "url" to profile(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
        )
        prefs.gestureSwipeLeftDelete = true
        for ((name, p) in fields) {
            val c = GestureConfig.from(prefs, p)
            assertFalse(c.flickUp, name)
            assertFalse(c.hints, name)
            assertFalse(c.predictsWords, name)
            // moving the caret, deleting a word and typing a symbol reveal nothing: they stay
            assertTrue(c.swipeLeftDelete && c.spaceTrackpad && c.flickDown, name)
        }
    }

    @Test
    fun theUsersNeverLearnSwitchAndASwitchedOffStripTakePredictionsAway() {
        prefs.incognitoForce = true
        assertFalse(GestureConfig.from(prefs, profile()).flickUp)
        prefs.resetAll()
        prefs.suggestions = false
        assertFalse(GestureConfig.from(prefs, profile()).flickUp)
    }

    @Test
    fun theNumberAndPhonePadsHaveNoGestures() {
        assertEquals(GestureConfig.OFF, GestureConfig.from(prefs, profile(InputType.TYPE_CLASS_NUMBER)))
        assertEquals(GestureConfig.OFF, GestureConfig.from(prefs, profile(InputType.TYPE_CLASS_PHONE)))
    }

    @Test
    fun theClassifierSettingsFollowTheConfig() {
        val s = GestureConfig(flickUp = true, flickDown = false, swipeLeftDelete = true, swipeRightUndo = true, spaceTrackpad = false, longPressTrackpad = true)
            .toGestureSettings(density = 2.5f, longPressMs = 420, swipeTyping = true)
        assertTrue(s.flickUpEnabled && s.flickLeftEnabled && s.flickRightEnabled && s.longPressTrackpadEnabled && s.swipeTypingEnabled)
        assertFalse(s.flickDownEnabled || s.spaceTrackpadEnabled)
        assertEquals(420L, s.longPressMillis)
        assertEquals(2.5f, s.density)
        // the floors for small keyboards and the system's touch slop reach the classifier
        val floors = GestureConfig.OFF.toGestureSettings(2f, 300, false, touchSlopPx = 21f)
        assertEquals(21f, floors.touchSlopPx)
        assertEquals(GestureConfig.MIN_FLICK_VERTICAL_DP, floors.minFlickVerticalDp)
        assertEquals(GestureConfig.MIN_FLICK_HORIZONTAL_DP, floors.minFlickHorizontalDp)
        assertFalse(GestureConfig.OFF.toGestureSettings(1f, 300, false).let { it.flickUpEnabled || it.flickLeftEnabled || it.spaceTrackpadEnabled })
    }

    // ---- shift ----

    @Test
    fun aFlickWordFollowsShiftLikeATypedLetter() {
        assertEquals("good", FlickCase.apply("good", ShiftState.OFF))
        assertEquals("Good", FlickCase.apply("good", ShiftState.ONCE))
        assertEquals("GOOD", FlickCase.apply("good", ShiftState.LOCKED))
        assertEquals("Good", FlickCase.shifted("good"))
        assertEquals("", FlickCase.apply("", ShiftState.ONCE))
    }

    // ---- the words behind the hints ----

    private class Source(val words: List<Pair<String, Int>>?) : SwipeWordSource {
        var loads = 0
        override fun isAvailable(languageId: String) = words != null
        override fun load(languageId: String): List<Pair<String, Int>> { loads++; return words!! }
    }

    private val seed = Source(listOf("the" to 250, "to" to 240, "good" to 200, "go" to 190, "great" to 180, "hello" to 120, "help" to 110, "hell" to 100))

    private fun request(composing: String = "", previous: List<String> = emptyList()) =
        SuggestionRequest(composing, previous, "en_qwerty", "en-US")

    private fun SeedFlickPredictor.map(request: SuggestionRequest, candidates: List<Candidate> = emptyList()) =
        predict(request, candidates).associate { it.letter to it.word }

    @Test
    fun withNothingTypedEachLetterGetsItsMostFrequentWord() {
        val m = SeedFlickPredictor(seed).map(request())
        assertEquals("the", m["t"])
        assertEquals("good", m["g"], "good beats go and great: the most frequent word of that letter")
        assertEquals("hello", m["h"])
    }

    @Test
    fun aTypedPrefixPutsTheCompletionOnTheKeyOfItsNextLetter() {
        val m = SeedFlickPredictor(seed).map(request("hel"))
        assertEquals(mapOf("l" to "hello", "p" to "help"), m, "hell is not longer than the prefix + 1: it continues with 'l' but hello is more frequent")
    }

    @Test
    fun theWordTypedSoFarIsNeverOfferedAsItsOwnCompletion() {
        val m = SeedFlickPredictor(seed).map(request("hell"))
        assertEquals(mapOf("o" to "hello"), m)
    }

    @Test
    fun theTypedPrefixKeepsItsCapitals() {
        assertEquals("Hello", SeedFlickPredictor(seed).map(request("He"))["l"])
        assertEquals("HELLO", SeedFlickPredictor(seed).map(request("HE"))["l"])
    }

    @Test
    fun theProvidersCandidatesComeFirstAndSkipTheTypedWord() {
        val candidates = listOf(
            Candidate("hel", CandidateKind.TYPED),
            Candidate("helmet", CandidateKind.COMPLETION),
            Candidate("hello", CandidateKind.COMPLETION),
        )
        val m = SeedFlickPredictor(seed).map(request("hel"), candidates)
        assertEquals("helmet", m["m"])
        assertEquals("hello", m["l"])
        assertEquals("help", m["p"], "the seed fills the letters the provider left empty")
    }

    @Test
    fun nextWordCandidatesGoOnTheKeyOfTheirFirstLetter() {
        val m = SeedFlickPredictor(seed).map(request(previous = listOf("thank")), listOf(Candidate("you", CandidateKind.NEXT_WORD)))
        assertEquals("you", m["y"])
    }

    @Test
    fun whenTwoWordsWantTheSameKeyTheFirstWins() {
        val words = SeedFlickPredictor(seed).predict(request(), listOf(Candidate("yes", CandidateKind.NEXT_WORD), Candidate("you", CandidateKind.NEXT_WORD)))
        assertEquals(listOf("yes"), words.filter { it.letter == "y" }.map { it.word })
        assertEquals(words.map { it.letter }.toSet().size, words.size, "one word per letter")
    }

    @Test
    fun aLanguageWithoutASeedListOnlyHasTheProvidersWords() {
        val p = SeedFlickPredictor(Source(null))
        assertEquals(emptyList(), p.predict(request(), emptyList()))
        assertEquals(listOf(FlickWord("w", "was")), p.predict(request(), listOf(Candidate("was", CandidateKind.NEXT_WORD))))
    }

    @Test
    fun theSeedListIsLoadedOnceNotPerKey() {
        val src = Source(seed.words)
        val p = SeedFlickPredictor(src)
        repeat(5) { p.predict(request("h"), emptyList()) }
        assertEquals(1, src.loads)
    }

    @Test
    fun theBundledEnglishListGivesNearlyEveryLetterAWord() {
        val bundled = object : SwipeWordSource {
            override fun isAvailable(languageId: String) = true
            override fun load(languageId: String) = SwipeTestSupport.englishWords
        }
        val m = SeedFlickPredictor(bundled).map(request())
        val missing = ('a'..'z').filter { m[it.toString()] == null }
        assertTrue(missing.size <= 3, "only rare letters may lack a word among the 2000 most frequent; missing $missing")
        for ((letter, word) in m) assertTrue(word.startsWith(letter))
    }

    @Test
    fun nothingHappensWithoutAPredictor() {
        assertEquals(emptyList(), NoFlickWords.predict(request(), emptyList()))
    }

    // ---- the number or symbol of a key ----

    private val letters = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
    private val symbols = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false)
    private fun alt(layout: io.github.namanwtf.kaon.keyboard.KeyboardLayout, letter: String, sym: io.github.namanwtf.kaon.keyboard.KeyboardLayout? = symbols) =
        SymbolAlternates.alternateFor(layout, layout.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == letter }, sym)

    @Test
    fun theTopRowGivesItsDigits() {
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), "qwertyuiop".map { alt(letters, it.toString()) })
    }

    @Test
    fun theOtherRowsGiveTheKeyAtTheSamePlaceOfTheSymbolsPage() {
        assertEquals("@", alt(letters, "a"))
        assertEquals("#", alt(letters, "s"))
        // the middle row is offset by half a key, so a letter sits between two symbols: a tie goes to the left one
        assertEquals(")", alt(letters, "l"))
        // bottom letter row: the symbols page has punctuation there
        val z = alt(letters, "z")
        assertNotNull(z)
        assertTrue(z.length == 1 && !z[0].isLetterOrDigit(), z)
    }

    @Test
    fun withTheNumberRowOnTheTopLettersStillGiveDigitsFromTheSymbolsPage() {
        val withRow = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true)
        assertEquals("1", alt(withRow, "q"))
        assertEquals("0", alt(withRow, "p"))
        assertEquals("@", alt(withRow, "a"), "rows are counted from the first row of letters, so the number row shifts nothing")
    }

    @Test
    fun withoutASymbolsPageOnlyHintedKeysHaveAnAlternate() {
        assertEquals("3", alt(letters, "e", null))
        assertNull(alt(letters, "a", null))
    }

    @Test
    fun keysThatAreNotLettersHaveNoAlternate() {
        val space = letters.keys.indexOfFirst { it.type == KeyType.SPACE }
        assertNull(SymbolAlternates.alternateFor(letters, space, symbols))
        assertNull(SymbolAlternates.alternateFor(letters, 999, symbols))
    }

    @Test
    fun everyLetterOfEveryShippedLatinLayoutHasAnAlternateOrNone() {
        // must never throw, whatever the row shapes are
        for (id in SwipeTestSupport.repo.languageIds) {
            val l = SwipeTestSupport.repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false)
            for (i in l.keys.indices) SymbolAlternates.alternateFor(l, i, symbols)
        }
    }
}
