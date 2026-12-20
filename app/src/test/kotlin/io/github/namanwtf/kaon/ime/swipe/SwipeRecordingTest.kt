package io.github.namanwtf.kaon.ime.swipe

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeRecord
import io.github.namanwtf.kaon.swipe.SwipeRecords
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Record my swipes to improve swipe typing", through the real path: a stroke through the keys, the real
 * [SwipeTypingController], [io.github.namanwtf.kaon.ime.InputLogic] telling a [SwipeRecorder] what became of the word, and a
 * [SwipeRecordStore] in a temporary folder. Off by default, nothing kept while off, never in a private field, the word kept is
 * the one recorded, and the store is capped, deleted and exported in the documented format.
 */
class SwipeRecordingTest {

    private val geo: LetterKeyGeometry = SwipeTestSupport.geometry("en_qwerty").first
    private val delivered = LinkedBlockingQueue<Runnable>()
    private val ctl = SwipeTypingController(
        words = KdicSwipeWordSource(dictionaries),
        guard = OpenNeuralGuard,
        deliver = { delivered.put(it) },
        engineFactory = { SwipeEngine.geometricOnly() },
    ).also {
        it.allowed = true
        it.languageId = "en_qwerty"
        it.onLetterKeys(geo)
    }
    private val records = ArrayList<SwipeRecord>()
    private val recorder = SwipeRecorder { records += it }
    private val k = HabitsKeyboard(language = "en_qwerty")

    init {
        k.logic.swipeOutcomes = recorder
        ctl.output = SwipeTypingController.Output { k.logic.onSwipeWords(it) }
        ctl.strokeOutput = SwipeTypingController.StrokeOutput { s, layout, lang, words ->
            recorder.onStroke(s.xs, s.ys, s.ts, s.size, layout, lang, KdicDictionaries.languageOf(lang), words)
        }
        k.field()
    }

    @AfterTest
    fun tearDown() = ctl.release()

    /** Swipes through the keys of [word]; returns the word that went into the text. */
    private fun swipe(word: String): String {
        val before = k.text
        val pts = SwipeTestSupport.trace(geo, word)
        val (x0, y0, t0) = pts.first()
        ctl.onStrokeStart(x0, y0, t0)
        for (p in pts.subList(1, pts.size - 1)) ctl.onStrokePoint(p.first, p.second, p.third)
        val last = pts.last()
        assertTrue(ctl.onStrokeEnd(last.first, last.second, last.third, false), "the stroke of \"$word\" is a swipe")
        assertNotNull(delivered.poll(60, TimeUnit.SECONDS), "the swipe of \"$word\" was decoded").run()
        assertTrue(k.text.startsWith(before), "${k.text}")
        return k.text.substring(before.length).trim()
    }

    @Test
    fun theSettingIsOffByDefaultAndTheRecorderStartsOff() {
        assertEquals("swipe_record", KaonPrefs.Keys.SWIPE_RECORD)
        assertFalse(KaonPrefs.Defaults.SWIPE_RECORD)
        assertTrue(KaonPrefs.Keys.SWIPE_RECORD in KaonPrefs.Keys.ALL)
        assertFalse(SwipeRecorder {}.enabled)
    }

    @Test
    fun nothingIsHeldOrWrittenWhileOff() {
        val dir = PredictionTestSupport.tempDir()
        val store = SwipeRecordStore({ File(dir, SwipeRecordStore.FOLDER) }, Executor { it.run() })
        val off = SwipeRecorder { store.add(it) }
        k.logic.swipeOutcomes = off
        rewire(off)
        swipe("hello")
        swipe("world")
        k.type("<")
        k.type("there ")
        swipe("again")
        k.field()
        assertFalse(File(dir, SwipeRecordStore.FOLDER).exists(), "no folder, no file")
        assertEquals(0, store.summary().swipes)
        // turned on later, nothing from before comes back
        off.enabled = true
        k.type("x ")
        assertEquals(0, store.summary().swipes)
    }

    @Test
    fun aSwipeIsRecordedWithItsWordOnceTheNextWordStarts() {
        recorder.enabled = true
        val first = swipe("hello")
        assertTrue(records.isEmpty(), "not yet: the word may still be taken back")
        val second = swipe("world")
        assertEquals(listOf(first), records.map { it.word })
        k.type("x")
        assertEquals(listOf(first), records.map { it.word }, "the next word is not finished yet: the word after may still put it back")
        k.type(" ")
        assertEquals(listOf(first, second), records.map { it.word })
        val r = records[0]
        assertEquals("en_qwerty", r.layoutId)
        assertEquals("en", r.language)
        assertTrue(r.offered.isNotEmpty() && r.offered.size <= SwipeRecorder.MAX_OFFERED, "${r.offered}")
        assertEquals(geo.letters.size, r.letters.length)
        assertTrue(r.xs.size > 2 && r.ts.first() == 0 && r.ts.last() > 0)
        // the stroke reads back in the frame of the letter keys: its first point is on the h key
        val h = r.letters.indexOf('h')
        val l = r.layout()
        assertTrue(kotlin.math.abs(r.xs[0] - l.centersX[h] * l.width) < r.keyWidth / 2, "${r.xs[0]} vs ${l.centersX[h] * l.width}")
    }

    @Test
    fun aWordPickedOnTheStripInsteadIsTheWordRecorded() {
        recorder.enabled = true
        swipe("hello")
        val other = k.bar.map { it.text }.drop(1).firstOrNull { it.isNotBlank() && it.all(Char::isLetter) } ?: return
        k.pick(other)
        swipe("world")
        assertEquals(listOf(other), records.map { it.word })
    }

    @Test
    fun aSwipeTakenBackIsRecordedWithTheWordTypedInItsPlace() {
        recorder.enabled = true
        swipe("hello")
        k.type("<") // backspace takes the swiped word back
        assertTrue(records.isEmpty())
        k.type("yellow ")
        assertEquals(listOf("yellow"), records.map { it.word })
        // and taken back twice, then swiped: both strokes get the swiped word
        records.clear()
        swipe("there")
        k.type("<")
        swipe("these")
        k.type("<")
        val meant = swipe("three")
        k.type("x ")
        assertEquals(listOf(meant, meant, meant), records.map { it.word })
    }

    @Test
    fun aSwipeTakenBackAndNotFollowedIsForgotten() {
        recorder.enabled = true
        swipe("hello")
        k.type("<")
        k.field() // left
        k.type("yellow ")
        assertTrue(records.isEmpty(), "${records.map { it.word }}")
    }

    @Test
    fun aSwipedWordDeletedWithAGestureIsNotRecorded() {
        recorder.enabled = true
        swipe("hello")
        k.type("^") // deletes the word: what was meant is not known
        k.type("yellow ")
        assertTrue(records.isEmpty(), "${records.map { it.word }}")
    }

    @Test
    fun turningItOffDropsWhatIsHeld() {
        recorder.enabled = true
        swipe("hello")
        recorder.enabled = false
        swipe("world")
        k.type("x ")
        assertTrue(records.isEmpty())
    }

    @Test
    fun nothingIsRecordedInPrivateFields() {
        val fields = listOf(
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) to EditorInfo.IME_ACTION_DONE,
            "visible password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) to EditorInfo.IME_ACTION_DONE,
            "no personalised learning (incognito tab)" to InputType.TYPE_CLASS_TEXT to (EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
            "no suggestions" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) to EditorInfo.IME_ACTION_SEND,
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) to EditorInfo.IME_ACTION_NEXT,
            "web address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) to EditorInfo.IME_ACTION_GO,
            "person's name" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME) to EditorInfo.IME_ACTION_NEXT,
            "postal address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS) to EditorInfo.IME_ACTION_NEXT,
        )
        recorder.enabled = true
        for ((what, ime) in fields) {
            val (_, type) = what
            k.field(inputType = type, imeOptions = ime)
            swipe("hello")
            swipe("world")
            k.type("<")
            k.type("x ")
            k.field()
            assertTrue(records.isEmpty(), "${what.first}: ${records.map { it.word }}")
        }
        // "Never learn" (Kaon's own incognito)
        k.logic.config.incognitoForce = true
        k.field()
        swipe("hello")
        swipe("world")
        k.type("x ")
        assertTrue(records.isEmpty(), "incognito: ${records.map { it.word }}")
        k.logic.config.incognitoForce = false
        // and the same in an ordinary field is recorded
        k.field()
        swipe("hello")
        swipe("world")
        assertEquals(1, records.size)
    }

    @Test
    fun theStoreKeepsTheNewestUpToItsCap() {
        val dir = PredictionTestSupport.tempDir()
        val store = SwipeRecordStore({ dir }, Executor { it.run() }, maxSwipes = 10, maxBytes = 1L shl 20)
        val r = sample()
        repeat(4) { store.add(r.copyWord("w$it")) }
        assertEquals(4, store.summary().swipes)
        repeat(30) { store.add(r.copyWord("v$it")) }
        val s = store.summary()
        assertTrue(s.swipes in 5..10, "between half and all of the cap: ${s.swipes}")
        val out = File(dir, "export.jsonl")
        assertEquals(s.swipes, store.exportTo(out))
        val words = out.readLines().drop(1).map { assertNotNull(SwipeRecords.decode(it)).word }
        assertEquals(s.swipes, words.size)
        assertEquals("v29", words.last(), "the newest is kept")
        assertEquals((30 - words.size until 30).map { "v$it" }, words, "oldest first, in order")
        // a fresh store over the same folder counts what is there
        assertEquals(s.swipes, SwipeRecordStore({ dir }, Executor { it.run() }, maxSwipes = 10).summary().swipes)
    }

    @Test
    fun theStoreIsCappedInBytesToo() {
        val dir = PredictionTestSupport.tempDir()
        val line = SwipeRecords.encode(sample()).length + 1L
        val store = SwipeRecordStore({ dir }, Executor { it.run() }, maxSwipes = 1000, maxBytes = line * 8)
        repeat(50) { store.add(sample().copyWord("w$it")) }
        assertTrue(store.summary().bytes <= line * 8 + 8, "${store.summary()}")
        assertTrue(store.summary().swipes in 3..8, "${store.summary()}")
    }

    @Test
    fun deleteRemovesEverySwipe() {
        val dir = PredictionTestSupport.tempDir()
        val store = SwipeRecordStore({ dir }, Executor { it.run() }, maxSwipes = 10)
        repeat(12) { store.add(sample().copyWord("w$it")) }
        assertTrue(store.summary().swipes > 0)
        store.clear()
        assertEquals(SwipeRecordStore.Summary(0, 0), store.summary())
        assertTrue(dir.listFiles().orEmpty().isEmpty(), "${dir.listFiles()?.map { it.name }}")
        store.add(sample())
        assertEquals(1, store.summary().swipes, "recording goes on after a delete")
    }

    @Test
    fun theExportedFileIsTheDocumentedFormat() {
        val dir = PredictionTestSupport.tempDir()
        val store = SwipeRecordStore({ dir }, Executor { it.run() })
        val recorded = ArrayList<SwipeRecord>()
        k.logic.swipeOutcomes = SwipeRecorder { recorded += it; store.add(it) }.also { it.enabled = true; rewire(it) }
        swipe("hello")
        swipe("world")
        k.type("x ")
        val out = File(dir, "out.jsonl")
        assertEquals(2, store.exportTo(out))
        val lines = out.readLines()
        assertEquals(SwipeRecords.HEADER, lines[0])
        assertTrue(SwipeRecords.isHeader(lines[0]))
        assertEquals(3, lines.size)
        for ((i, line) in lines.drop(1).withIndex()) {
            val back = assertNotNull(SwipeRecords.decode(line))
            assertEquals(SwipeRecords.encode(recorded[i]), SwipeRecords.encode(back), "round trip")
        }
    }

    // ---- what follows a swipe decides its word, and only where the swiped word was ----

    private var now = 0L
    private val fake = ArrayList<SwipeRecord>()
    private var recordableNow = true
    private var gen = 0
    private val clocked = SwipeRecorder(clock = { now }, recordableNow = { recordableNow && k.logic.swipeRecordable }, generation = { gen }) { fake += it }

    /** Hands [clocked] a small stroke, then [words] to the typing logic as a swipe's words (best first). */
    private fun fakeSwipe(vararg words: String) {
        val l = io.github.namanwtf.kaon.swipe.SwipeLayout("abc".toCharArray(), floatArrayOf(0.2f, 0.5f, 0.8f), floatArrayOf(0.5f, 0.5f, 0.5f), 0f, 0f, 300f, 100f, 100f)
        clocked.onStroke(floatArrayOf(60f, 150f, 240f), floatArrayOf(50f, 50f, 50f), longArrayOf(5, 25, 45), 3, l, "en_qwerty", "en", words.toList())
        k.logic.onSwipeWords(words.toList())
    }

    private fun useClocked(pairs: Boolean = false) {
        clocked.enabled = true
        k.logic.swipeOutcomes = clocked
        if (pairs) {
            k.logic.config.pairsBySentence = true
            k.logic.config.pairsWordAfter = true
            k.logic.config.lightGrammar = true
            k.logic.config.fixApostrophes = true
            k.logic.config.fixApostrophesSwipe = true
        }
        k.field()
    }

    private fun moveCursor(to: Int) {
        k.editor.userMovesCursor(to)
        k.logic.onSelectionUpdate(to, to, -1, -1)
    }

    @Test
    fun aSwipeTakenBackThenABackspaceIntoTheWordBeforeIsNotRecordedWithThatWord() {
        useClocked()
        k.type("Zarina ")
        fakeSwipe("hello", "help")
        k.type("<") // takes the swipe back
        k.type("<") // and into "Zarina": the word reopened is not the word meant
        k.type(" ")
        k.field()
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
    }

    @Test
    fun aSwipeTakenBackThenMoreDeletedIsNotRecordedWithTheNextWord() {
        useClocked()
        k.type("I was ")
        fakeSwipe("hello", "help")
        k.type("<<<<<<")
        k.type("sad ")
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
        assertFalse("ssad" in k.text)
    }

    @Test
    fun aSwipeTakenBackThenTheCursorMovedIsNotRecorded() {
        useClocked()
        k.type("one two ")
        fakeSwipe("hello", "help")
        k.type("<")
        moveCursor(3)
        k.type(" yellow ")
        k.field()
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
        // nor does a swipe there take the stroke taken back
        k.type("one two ")
        fakeSwipe("hello", "help")
        k.type("<")
        moveCursor(3)
        fakeSwipe("world", "word")
        k.type(" x ")
        assertEquals(listOf("world"), fake.map { it.word }, "only the new stroke, with its own word")
    }

    @Test
    fun aSwipeTakenBackAndTypedTooLateIsNotRecorded() {
        useClocked()
        fakeSwipe("hello", "help")
        k.type("<")
        now += SwipeRecorder.UNDO_WINDOW_MS + 1
        k.type("yellow ")
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
        fakeSwipe("hello", "help")
        k.type("<")
        now += SwipeRecorder.UNDO_WINDOW_MS - 1
        k.type("yellow ")
        assertEquals(listOf("yellow"), fake.map { it.word })
    }

    @Test
    fun aSwipeTakenBackThenAPasteOrANewLineIsNotRecorded() {
        useClocked()
        fakeSwipe("hello", "help")
        k.type("<")
        k.logic.pasteText("pasted ")
        k.type("yellow ")
        fakeSwipe("hello", "help")
        k.type("<")
        k.type("|yellow ")
        k.field()
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
    }

    @Test
    fun aSwipedWordEditedAfterTheCursorWentIntoItIsNotRecorded() {
        useClocked()
        fakeSwipe("hello", "help")
        moveCursor(4) // into "hello"
        k.type("<p")
        k.type(" ")
        k.field()
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
        // and a word kept (a mark typed after it), then edited before the next word is finished
        fakeSwipe("hello", "help")
        k.type(",")
        moveCursor(3)
        k.type("<")
        k.field()
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
    }

    @Test
    fun aSwipedPairWordPutBackByTheWordAfterIsRecordedAsItEndsUp() {
        useClocked(pairs = true)
        k.type("don't think ")
        fakeSwipe("ill", "I'll", "i'll")
        assertTrue(k.text.endsWith("I'll "), k.text)
        k.type("of me ")
        assertEquals("don't think ill of me ", k.text)
        k.field()
        assertEquals(listOf("ill"), fake.map { it.word }, "the word as it ended up, not the contraction")
        // put back, then restored by backspace: the contraction
        fake.clear()
        k.type("don't think ")
        fakeSwipe("ill", "I'll", "i'll")
        k.type("of ")
        assertEquals("don't think ill of ", k.text)
        k.type("<")
        assertEquals("don't think I'll of ", k.text)
        k.type("me ")
        k.field()
        assertEquals(listOf("I'll"), fake.map { it.word })
    }

    @Test
    fun theLastSwipedWordBeforeSendIsRecorded() {
        useClocked()
        fakeSwipe("hello", "help")
        fakeSwipe("world", "word")
        k.logic.onEnter()
        // the chat app empties its field after Send: reported as the cursor moving
        moveCursor(0)
        k.field()
        assertEquals(listOf("hello", "world"), fake.map { it.word })
    }

    @Test
    fun aSwipedWordAfterAWordPutBackTakenBackWaitsForTheWordMeant() {
        useClocked(pairs = true)
        k.type("do you think ")
        fakeSwipe("hell", "he'll", "help")
        fakeSwipe("exists", "exist", "exits")
        assertEquals("do you think hell exists ", k.text)
        k.type("<")
        assertEquals("do you think he'll ", k.text, "the swipe taken back, and the contraction with it")
        k.type("exist ")
        k.field()
        assertEquals(listOf("exist", "he'll"), fake.map { it.word }.sorted(), "the contraction as it ended up, the stroke with the word meant")
    }

    @Test
    fun recordingNeedsTheMarkOfThisInstall() {
        val dir = PredictionTestSupport.tempDir()
        val folder = File(dir, SwipeRecordStore.FOLDER)
        val store = SwipeRecordStore({ folder }, Executor { it.run() })
        assertFalse(store.recordingAllowed(), "not turned on here")
        // the setting came on with a transfer, a restore or cleared data: off, and turned off
        var turnedOff = 0
        assertFalse(store.recordingOn(true) { turnedOff++ })
        assertEquals(1, turnedOff)
        assertFalse(store.recordingOn(false) { turnedOff++ })
        assertEquals(1, turnedOff, "a setting that is off is left alone")
        // turned on here
        assertTrue(store.allowRecording())
        assertTrue(store.recordingAllowed())
        assertTrue(store.recordingOn(true) { turnedOff++ })
        assertEquals(1, turnedOff)
        // Delete keeps it; the mark is not a swipe, and is never in what is shared
        store.add(sample())
        store.clear()
        assertTrue(store.recordingAllowed())
        assertEquals(SwipeRecordStore.Summary(0, 0), store.summary())
        store.add(sample())
        val out = File(dir, "out.jsonl")
        assertEquals(1, store.exportTo(out))
        assertEquals(2, out.readLines().size)
        // the next start of the keyboard sees it; another install (a new folder) does not
        assertTrue(SwipeRecordStore({ folder }, Executor { it.run() }).recordingAllowed())
        assertFalse(SwipeRecordStore({ File(PredictionTestSupport.tempDir(), SwipeRecordStore.FOLDER) }, Executor { it.run() }).recordingAllowed())
    }

    @Test
    fun aSwipeOverTheLockScreenOrAfterNeverLearnIsNotRecorded() {
        useClocked()
        recordableNow = false // the lock screen is up when the stroke comes
        fakeSwipe("hello", "help")
        recordableNow = true
        fakeSwipe("world", "word")
        k.type("x ")
        assertEquals(listOf("world"), fake.map { it.word })
        // "Never learn" turned on before the word is written: nothing
        fake.clear()
        fakeSwipe("hello", "help")
        k.logic.config.incognitoForce = true
        fakeSwipe("world", "word")
        k.type("x ")
        k.field()
        k.logic.config.incognitoForce = false
        assertTrue(fake.isEmpty(), "${fake.map { it.word }}")
    }

    @Test
    fun swipesHeldWhenEverySwipeIsDeletedAreNotWrittenAfter() {
        useClocked()
        fakeSwipe("hello", "help")
        gen++ // Delete
        fakeSwipe("world", "word")
        k.type("x ")
        assertEquals(listOf("world"), fake.map { it.word })
        // and the store drops what waited for its writer
        val dir = PredictionTestSupport.tempDir()
        val queued = ArrayList<Runnable>()
        val store = SwipeRecordStore({ dir }, Executor { queued += it })
        store.add(sample())
        store.clear()
        queued.forEach { it.run() }
        assertEquals(0, store.summary().swipes)
        assertTrue(store.generation > 0)
    }

    @Test
    fun onlyPlainWordsAreRecorded() {
        for (w in listOf("hello", "I'll", "I’m", "lose-lose", "naïve", "नमस्ते")) assertTrue(SwipeRecorder.keepable(w), w)
        for (w in listOf("", "abc123", "x@y.z", "4711", "a".repeat(SwipeRecorder.MAX_WORD + 1), "two words", "-", "'")) {
            assertFalse(SwipeRecorder.keepable(w), w)
        }
    }

    @Test
    fun aLineCutShortIsEndedBeforeTheNextSwipe() {
        val dir = PredictionTestSupport.tempDir()
        File(dir, "swipes-new.jsonl").writeText(SwipeRecords.encode(sample()) + "\n{\"format\":\"kaon-swip")
        val store = SwipeRecordStore({ dir }, Executor { it.run() })
        store.add(sample().copyWord("after"))
        val lines = File(dir, "swipes-new.jsonl").readLines()
        assertEquals(3, lines.size, "$lines")
        assertEquals("after", assertNotNull(SwipeRecords.decode(lines.last())).word)
        assertEquals(null, SwipeRecords.decode(lines[1]))
    }

    private fun rewire(r: SwipeRecorder) {
        ctl.strokeOutput = SwipeTypingController.StrokeOutput { s, layout, lang, words ->
            r.onStroke(s.xs, s.ys, s.ts, s.size, layout, lang, KdicDictionaries.languageOf(lang), words)
        }
    }

    private fun sample(): SwipeRecord {
        val layout = io.github.namanwtf.kaon.swipe.SwipeLayout("abc".toCharArray(), floatArrayOf(0.2f, 0.5f, 0.8f), floatArrayOf(0.5f, 0.5f, 0.5f), 0f, 0f, 300f, 100f, 100f)
        return assertNotNull(SwipeRecord.of("en_qwerty", "en", "abc", listOf("abc"), layout, floatArrayOf(60f, 150f, 240f), floatArrayOf(50f, 50f, 50f), longArrayOf(5, 25, 45), 3))
    }

    private fun SwipeRecord.copyWord(w: String) = SwipeRecord(layoutId, language, w, offered, letters, centersX, centersY, boxWidth, boxHeight, keyWidth, xs, ys, ts)

    private companion object {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    }
}
