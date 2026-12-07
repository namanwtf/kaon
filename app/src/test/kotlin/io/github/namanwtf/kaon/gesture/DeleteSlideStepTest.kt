package io.github.namanwtf.kaon.gesture

import android.text.InputType
import android.view.MotionEvent
import io.github.namanwtf.kaon.gestures.GestureSensitivity
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardListener
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.ShiftState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * How many words a slide from backspace selects for how far the finger goes, on the real view, the real gesture interpreter
 * and the real typing logic, at the widths of the owner's foldable (density 3): the outer screen (411 dp, letter keys 40.5 dp
 * apart centre to centre) and the inner one unfolded (the keys 600 dp wide at the comfortable width, 59.5 dp apart; and edge
 * to edge, 83.5 dp apart), and a phone sideways (90 dp apart). Slide lengths are in keys crossed, centre to centre, as a
 * thumb counts them on the phone.
 *
 * The owner's report on 0.1.7: "back space swipe now select everything I type and delete the whole sentence than just one
 * word". The cause was the step (half a key width per word): a natural slide of 3 or 4 keys selected 5 to 7 words. A short
 * slide now selects one word and each further word takes about one more key crossed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DeleteSlideStepTest {

    private class Provider : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {}
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    /**
     * The keyboard wired to the real typing logic, as the service does it. With [lateEchoes] the field reports each of its
     * states one step late, as some messaging apps do: the report of the previous change arrives after the next one was made.
     */
    private class Host(val logic: InputLogic, val ed: FakeTextEditor, val lateEchoes: Boolean) : KeyboardListener, GestureHost {
        val selections = ArrayList<Int>()
        private var pending: IntArray? = null

        private fun echo() {
            if (!lateEchoes) return
            pending?.let { logic.onSelectionUpdate(it[0], it[1], it[2], it[3]) }
            val comp = ed.composing.length
            pending = intArrayOf(ed.selStart, ed.selEnd, if (comp > 0) ed.selStart - comp else -1, if (comp > 0) ed.selStart else -1)
        }

        override fun onText(text: String, key: KeyDef, fromPopup: Boolean) = logic.onText(text)
        override fun onDelete(repeatCount: Int) { logic.onDelete(repeatCount); echo() }
        override fun onSpace() = logic.onSpace()
        override fun onEnter() {}
        override fun onLayerSwitch(target: LayerKind) {}
        override fun onLanguageSwitch() {}
        override fun onLanguagePicker() {}
        override fun onShiftChanged(state: ShiftState) {}
        override fun onOneHandedExit() {}
        override fun onDeleteSlideArm() = logic.armDeleteSlide()
        override fun onDeleteSlideDisarm() = logic.disarmDeleteSlide()
        override fun onDeleteSlideStart() = logic.beginDeleteSlide()
        override fun onDeleteSlideSelect(units: Int): Int {
            selections += units
            return logic.selectForDeleteSlide(units).also { echo() }
        }
        override fun onDeleteSlideEnd(delete: Boolean) = logic.endDeleteSlide(delete)
        override fun canUndoWordDeletion() = logic.canUndoWordDeletion()
    }

    private enum class Screen(val widthDp: Int, val boost: Float) {
        OUTER(411, 1f), UNFOLDED(600, 1.14f), UNFOLDED_FULL(840, 1f),

        /** A phone turned sideways: keys 85 dp wide, 90 dp apart. */
        LANDSCAPE(900, 1f),
    }

    /** Which page the finger slides on: the letters, or the first symbols page (fresh, or after a touch on the letters). */
    private enum class Page { LETTERS, SYMBOLS, SYMBOLS_AFTER_LETTERS }

    private class Run(val text: String, val ed: FakeTextEditor, val host: Host, val logic: InputLogic) {
        /** Words the lift deleted (the touch-down's delete of one character, when nothing was selected, is no word). */
        val wordsDeleted: Int get() {
            val total = text.trim().split(' ').size
            return total - ed.text.toString().trim().split(' ').count { it.isNotEmpty() }
        }
    }

    /**
     * Types [text] into a fresh field, then the finger goes down on the delete key and slides left by [keys] keys crossed
     * (the letter keys' centre-to-centre distance) over [ms] milliseconds (a sample every 8 ms, easing out at the end as a
     * thumb does), and lifts.
     */
    private fun slide(
        screen: Screen,
        text: String,
        keys: Float,
        ms: Long,
        sensitivity: GestureSensitivity = GestureSensitivity.NORMAL,
        password: Boolean = false,
        lateEchoes: Boolean = false,
        path: ((Float) -> Float)? = null,
        page: Page = Page.LETTERS,
    ): Run {
        val config = GestureRig.ALL_ON.copy(deleteSlide = true, sensitivity = sensitivity, deleteSlideByCharacter = password)
        val rig = GestureRig(config = config, attach = true, widthPx = screen.widthDp * 3, rowBoost = screen.boost)
        val logic = InputLogic(Provider(), Recorder()) { 10_000L }
        val ed = FakeTextEditor()
        val type = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        logic.startInput(ed, InputProfile.from(type, 0, null, 0))
        for (ch in text) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
        val host = Host(logic, ed, lateEchoes)
        rig.view.listener = host
        rig.view.gestureHost = host
        // what the thumb crosses per key: from the centre of one letter key to the centre of the next
        val w = rig.centre(rig.indexOfLetter("g")).first - rig.centre(rig.indexOfLetter("f")).first
        if (page == Page.SYMBOLS_AFTER_LETTERS) {
            rig.view.gestureHost = rig.events
            rig.view.listener = rig.events
            rig.tap(rig.layout.keys.indexOfFirst { it.type == KeyType.DELETE }) // a touch on the letters page's delete key
            rig.view.gestureHost = host
            rig.view.listener = host
        }
        if (page != Page.LETTERS) rig.showLayer(LayerKind.SYMBOLS1)
        val (x, y) = rig.centre(rig.layout.keys.indexOfFirst { it.type == KeyType.DELETE })
        val f = GestureRig.Finger(0, x, y)
        val t0 = 100_000L
        rig.send(t0, t0, MotionEvent.ACTION_DOWN, listOf(f))
        val n = maxOf(1, (ms / 8).toInt())
        var t = t0
        for (i in 1..n) {
            t = t0 + i * ms / n
            val p = i.toFloat() / n
            f.x = x - keys * w * (path?.invoke(p) ?: (1 - (1 - p) * (1 - p)))
            rig.send(t0, t, MotionEvent.ACTION_MOVE, listOf(f))
        }
        rig.send(t0, t + 8, MotionEvent.ACTION_UP, listOf(f))
        return Run(text, ed, host, logic)
    }

    private val sentence = "hey how are you doing today and then we will see what happens next"

    // ---- the owner's scenario ----

    @Test
    fun aShortSlideDeletesOnlyTheLastWordOnTheUnfoldedScreen() {
        for (keys in listOf(1.5f, 2f)) {
            val r = slide(Screen.UNFOLDED, "hey how are you doing", keys, 300)
            assertEquals("hey how are you ", r.ed.text.toString(), "a $keys-key slide, unfolded")
            assertEquals("hey how are you |", r.ed.dump())
            assertTrue(r.logic.undoWordDeletion(), "undo puts the word back")
            assertEquals("hey how are you doing|", r.ed.dump())
        }
    }

    @Test
    fun aShortSlideDeletesOnlyTheLastWordOnTheOuterScreen() {
        for (keys in listOf(1.5f, 2f)) {
            val r = slide(Screen.OUTER, "hey how are you doing", keys, 300)
            assertEquals("hey how are you ", r.ed.text.toString(), "a $keys-key slide, outer screen")
            assertTrue(r.logic.undoWordDeletion())
            assertEquals("hey how are you doing|", r.ed.dump())
        }
    }

    @Test
    fun aShortSlideStillDeletesOneWordWhenTheAppReportsItsSelectionLate() {
        for (screen in listOf(Screen.OUTER, Screen.UNFOLDED)) {
            val r = slide(screen, "hey how are you doing", 1.5f, 300, lateEchoes = true)
            assertEquals("hey how are you ", r.ed.text.toString(), "$screen")
            val more = slide(screen, "hey how are you doing", 3.5f, 400, lateEchoes = true)
            assertEquals("hey how ", more.ed.text.toString(), "$screen: three words, as many as were selected")
        }
    }

    // ---- words per slide length ----

    private val lengths = listOf(0.5f, 1.25f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 5f)

    private fun table(screen: Screen, sensitivity: GestureSensitivity, fast: Boolean) =
        lengths.map { slide(screen, sentence, it, if (fast) 64 else 150L + 150L * it.toLong(), sensitivity).wordsDeleted }

    @Test
    fun wordsPerSlideLengthAtNormal() {
        // one word per key crossed on both screens: 1.25 to 2 keys one word, 3 keys two, 4 keys three (0.1.7: 5 to 7 words)
        val both = listOf(0, 1, 1, 1, 2, 2, 3, 3, 4)
        for (fast in listOf(false, true)) {
            assertEquals(both, table(Screen.OUTER, GestureSensitivity.NORMAL, fast), "outer, fast $fast")
            assertEquals(both, table(Screen.UNFOLDED, GestureSensitivity.NORMAL, fast), "unfolded, fast $fast")
            // edge to edge unfolded the keys are 83.5 dp apart: the step stops at 64 dp (at Normal), so a word takes about 0.8 of a key
            assertEquals(listOf(0, 1, 1, 2, 3, 3, 4, 5, 6), table(Screen.UNFOLDED_FULL, GestureSensitivity.NORMAL, fast), "full, fast $fast")
        }
    }

    @Test
    fun wordsPerSlideLengthFollowTheGestureSensitivity() {
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 4, 4, 5), table(Screen.OUTER, GestureSensitivity.LIGHT, false), "Light, outer")
        assertEquals(listOf(0, 0, 1, 1, 1, 2, 2, 3, 3), table(Screen.OUTER, GestureSensitivity.FIRM, false), "Firm, outer")
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 4, 4, 6), table(Screen.UNFOLDED, GestureSensitivity.LIGHT, false), "Light, unfolded")
        assertEquals(listOf(0, 0, 1, 1, 1, 2, 2, 3, 3), table(Screen.UNFOLDED, GestureSensitivity.FIRM, false), "Firm, unfolded")
        for (screen in listOf(Screen.OUTER, Screen.UNFOLDED)) {
            val light = table(screen, GestureSensitivity.LIGHT, false)
            val normal = table(screen, GestureSensitivity.NORMAL, false)
            val firm = table(screen, GestureSensitivity.FIRM, false)
            for (i in lengths.indices) assertTrue(light[i] >= normal[i] && normal[i] >= firm[i], "$screen ${lengths[i]} keys: $light $normal $firm")
        }
    }

    @Test
    fun wideKeysNeedNoLongSlideTheStepStopsAt64DpAndTheSensitivityStillCounts() {
        // a phone sideways (keys 90 dp apart) and an unfolded keyboard edge to edge (83.5 dp): a word every 64 dp at Normal,
        // 51 dp at Light, 80 dp at Firm (the cap comes before the sensitivity)
        assertEquals(listOf(0, 2, 2, 3, 4, 5, 6, 6, 8), table(Screen.LANDSCAPE, GestureSensitivity.LIGHT, false), "landscape, Light")
        assertEquals(listOf(0, 1, 2, 2, 3, 4, 4, 5, 6), table(Screen.LANDSCAPE, GestureSensitivity.NORMAL, false), "landscape, Normal")
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 5), table(Screen.LANDSCAPE, GestureSensitivity.FIRM, false), "landscape, Firm")
        assertEquals(listOf(0, 1, 2, 3, 3, 4, 5, 6, 8), table(Screen.UNFOLDED_FULL, GestureSensitivity.LIGHT, false), "full, Light")
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 5), table(Screen.UNFOLDED_FULL, GestureSensitivity.FIRM, false), "full, Firm")
    }

    @Test
    fun theSymbolsPageCountsAsTheLettersPage() {
        val keys = listOf(1.25f, 2f, 3f, 4f, 5f)
        val letters = keys.map { slide(Screen.OUTER, sentence, it, 300).wordsDeleted }
        assertEquals(listOf(1, 1, 2, 3, 4), letters)
        // the symbols page has no letter keys: it uses the letters' pitch (or its own top row's, which is the same)
        assertEquals(letters, keys.map { slide(Screen.OUTER, sentence, it, 300, page = Page.SYMBOLS).wordsDeleted }, "symbols")
        assertEquals(letters, keys.map { slide(Screen.OUTER, sentence, it, 300, page = Page.SYMBOLS_AFTER_LETTERS).wordsDeleted }, "symbols after letters")
        assertEquals(letters, keys.map { slide(Screen.UNFOLDED, sentence, it, 300, page = Page.SYMBOLS).wordsDeleted }, "symbols, unfolded")
    }

    @Test
    fun aPasswordFieldGoesByCharacterAboutTwoPerKey() {
        for (screen in listOf(Screen.OUTER, Screen.UNFOLDED)) {
            val chars = listOf(0.75f, 1f, 2f, 3f, 4f).map { 13 - slide(screen, "secretpassword", it, 300, password = true).ed.text.length }
            // the first character one whole step past the slop, as in 0.1.7: three quarters of a key selects nothing
            assertEquals(listOf(0, 1, 3, 5, 7), chars, "$screen: characters selected besides the touch-down's own delete")
        }
    }

    @Test
    fun theWordsAreThoseOfDeleteWordInRealText() {
        // the comma is a unit of its own, as for delete word: four units back from "you" end just after "Hi"
        assertEquals("Hi, how ", slide(Screen.OUTER, "Hi, how are you", 2.5f, 300).ed.text.toString())
        assertEquals("Hi, ", slide(Screen.OUTER, "Hi, how are you", 3.5f, 300).ed.text.toString())
        assertEquals("Hi", slide(Screen.OUTER, "Hi, how are you", 4.5f, 300).ed.text.toString())
        val typing = slide(Screen.OUTER, "hey how are you doi", 1.5f, 300)
        assertEquals("hey how are you ", typing.ed.text.toString(), "the word still being typed is the first word, whole")
    }

    // ---- speed ----

    @Test
    fun aFastSlideFollowsTheFingerAndNeverOvershootsWhatThePositionSays() {
        for (screen in listOf(Screen.OUTER, Screen.UNFOLDED)) {
            // one sample straight across 3.5 keys: the three words that position gives, at once, and no more
            val jump = slide(screen, sentence, 3.5f, 8)
            assertEquals(listOf(3), jump.host.selections, "$screen")
            assertEquals(3, jump.wordsDeleted)
            // a fling that runs out to 4 keys and comes back to 1.5 before the lift: the words of where the finger is
            val fling = slide(screen, sentence, 4f, 96, path = { p -> if (p < 0.5f) 2 * p else 1f - 1.25f * (p - 0.5f) })
            assertEquals(3, fling.host.selections.max(), "$screen: ${fling.host.selections}")
            assertEquals(1, fling.wordsDeleted, "$screen: back at 1.5 keys, one word")
        }
    }
}
