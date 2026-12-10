package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The suggestion strip with its toolbar, Undo chip, emoji suggestions and emoji search: never a blank gap, never a change of
 * height, and every tap target does what it says.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SuggestionStripToolbarTest {
    private val theme = KeyboardThemes.kaonDark()
    private lateinit var activity: Activity

    private val items = listOf(
        ToolbarItem(1, "Emoji", R.drawable.ic_tb_emoji),
        ToolbarItem(2, "Settings", R.drawable.ic_tb_settings),
    )

    private val words = listOf(
        Candidate("hello", CandidateKind.TYPED),
        Candidate("help", CandidateKind.COMPLETION),
        Candidate("helmet", CandidateKind.COMPLETION),
    )

    private fun strip(width: Int = 360): SuggestionStripView {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        s.setTheme(theme)
        activity.setContentView(s, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT))
        s.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, width, s.measuredHeight)
        return s
    }

    private fun relayout(s: SuggestionStripView, width: Int) {
        s.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, width, s.measuredHeight)
    }

    private fun tap(s: View, x: Float, y: Float = 22f) {
        val t = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 30)) {
            val e = MotionEvent.obtain(t, at, action, x, y, 0)
            s.dispatchTouchEvent(e)
            e.recycle()
        }
    }

    private fun tapCentre(s: View, r: Rect) = tap(s, r.exactCenterX(), r.exactCenterY())

    private fun node(s: View, id: Int): AccessibilityNodeInfoCompat? {
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        return provider.createAccessibilityNodeInfo(id)
    }

    private fun bounds(s: View, id: Int): Rect {
        val r = Rect()
        node(s, id)!!.getBoundsInParent(r)
        return r
    }

    private fun picture(s: SuggestionStripView): Bitmap = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888).also { s.draw(Canvas(it)) }

    /** How many pixels of the drawn row differ from the strip's background. */
    private fun inked(s: SuggestionStripView): Int {
        val bmp = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888)
        s.draw(Canvas(bmp))
        var n = 0
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) if (bmp.getPixel(x, y) != theme.stripBackground) n++
        return n
    }

    // ---- never blank ----

    @Test
    fun withoutAToolbarAnEmptyRowIsBlankAsItAlwaysWas() {
        val s = strip()
        assertEquals(0, inked(s))
    }

    @Test
    fun withAToolbarTheEmptyRowShowsItsButtons() {
        for (width in listOf(360, 700, 1100)) {
            val s = strip(width)
            s.toolbarItems = items
            relayout(s, width)
            assertTrue(inked(s) > 800, "the idle row at $width px is blank: ${inked(s)}")
        }
    }

    @Test
    fun theIdleRowShowsTheWordsWhenThereIsRoomAndOnlyIconsWhenThereIsNot() {
        val wide = strip(700)
        wide.toolbarItems = items
        relayout(wide, 700)
        val narrow = strip(150)
        narrow.toolbarItems = items
        relayout(narrow, 150)
        assertTrue(bounds(wide, 100).width() > bounds(narrow, 100).width(), "pills shrink to icons on a very narrow strip")
        assertTrue(bounds(narrow, 101).right <= 150, "and still fit")
    }

    private val density get() = RuntimeEnvironment.getApplication().resources.displayMetrics.density

    /** Nine buttons (every toolbar choice) with labels too long for a row of words: icons only. */
    private val nine = (1..9).map { ToolbarItem(it, "Button number $it", R.drawable.ic_tb_emoji) }

    @Test
    fun iconsThatFitAreDrawnAsTheyAlwaysWereEvenWithLessThanAGapToSpare() {
        val n = nine.size
        val pad = 6f * density
        val icon = 40f * density
        // the row's padding at both ends, n icons and the n - 1 gaps between them, and 3 dp to spare (less than one gap)
        val width = ceil(pad + n * icon + (n - 1) * pad + pad + 3f * density).toInt()
        val s = strip(width)
        s.toolbarItems = nine
        relayout(s, width)
        for (i in 0 until n) {
            val b = bounds(s, 100 + i)
            // each icon where it always was: its tap area (48 dp, wider than the icon) centred on it
            assertEquals(pad + i * (icon + pad) + icon / 2f, b.exactCenterX(), 1f, "button $i at its place of 0.1.25: $b")
            assertEquals((48f * density).roundToInt().toFloat(), b.width().toFloat(), 1f, "button $i: $b")
        }
    }

    @Test
    fun iconsThatWouldRunPastTheEndShareTheRowAndTheirTapAreasDoNotOverlap() {
        val n = nine.size
        val width = ((6f + n * 46f - 40f) * density).toInt()
        val s = strip(width)
        s.toolbarItems = nine
        relayout(s, width)
        val tapped = ArrayList<Int>()
        s.onToolbarItem = { tapped += it }
        var before = 0
        for (i in 0 until n) {
            val b = bounds(s, 100 + i)
            assertTrue(b.width() > 0 && b.right <= width, "button $i on the row: $b of $width")
            assertTrue(b.left >= before, "button $i does not overlap the one before: $b, that one ends at $before")
            before = b.right
            tapCentre(s, b)
        }
        assertEquals(nine.map { it.id }, tapped, "each tap reaches its own button")
    }

    @Test
    fun withSuggestionsTheyTakeTheRowAndAToggleStaysReachable() {
        val s = strip()
        s.toolbarItems = items
        s.setCandidates(words)
        relayout(s, 360)
        assertEquals(activity.getString(R.string.toolbar_open), node(s, 20)!!.contentDescription.toString(), "the toggle")
        assertTrue(bounds(s, 20).width() > 0)
        assertTrue(inked(s) > 500)
    }

    @Test
    fun theHeightNeverChanges() {
        val s = strip()
        val h = s.measuredHeight
        assertTrue(h > 0)
        val states = listOf<() -> Unit>(
            { s.toolbarItems = items },
            { s.setCandidates(words) },
            { s.toolbarOpen = true },
            { s.toolbarOpen = false },
            { s.showUndo("Undo") },
            { s.setEmojiSuggestions(listOf("🍕")) },
            { s.setSearch(StripSearch("pi", listOf("🍕"), listOf("pizza"), "Search", "Nothing")) },
            { s.setSearch(null) },
            { s.setCandidates(emptyList()) },
            { s.setVoiceStatus(VoiceStripStatus("Listening", false)) },
        )
        for (state in states) {
            state()
            relayout(s, 360)
            assertEquals(h, s.measuredHeight)
            assertEquals(h, s.height)
        }
    }

    // ---- toolbar ----

    @Test
    fun tappingAButtonReportsItsId() {
        val s = strip()
        s.toolbarItems = items
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        tapCentre(s, bounds(s, 100))
        tapCentre(s, bounds(s, 101))
        assertEquals(listOf(1, 2), got)
    }

    @Test
    fun tappingBetweenButtonsOrBeyondThemDoesNothing() {
        val s = strip()
        s.toolbarItems = items
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        s.onCandidateClick = { got += 99 }
        tap(s, 350f)
        assertEquals(emptyList(), got)
    }

    @Test
    fun theButtonsAreReadAndActivatedByAScreenReader() {
        val s = strip()
        s.toolbarItems = items
        relayout(s, 360)
        assertEquals("Emoji", node(s, 100)!!.contentDescription.toString())
        assertEquals("Settings", node(s, 101)!!.contentDescription.toString())
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        assertTrue(provider.performAction(101, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf(2), got)
    }

    @Test
    fun aDisabledButtonIsDimmedTellsAScreenReaderAndIgnoresTaps() {
        val s = strip()
        s.toolbarItems = listOf(ToolbarItem(3, "Undo", R.drawable.ic_tb_undo, enabled = false), items[0])
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        tapCentre(s, bounds(s, 100))
        assertEquals(emptyList(), got, "a disabled button does nothing")
        assertFalse(node(s, 100)!!.isEnabled)
        assertTrue(node(s, 101)!!.isEnabled)
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        assertFalse(provider.performAction(100, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        // enabled again with the same button: the same place, and taps work
        val before = bounds(s, 100)
        s.toolbarItems = listOf(ToolbarItem(3, "Undo", R.drawable.ic_tb_undo, enabled = true), items[0])
        relayout(s, 360)
        assertEquals(before, bounds(s, 100))
        tapCentre(s, bounds(s, 100))
        assertEquals(listOf(3), got)
    }

    @Test
    fun aSwitchButtonIsAToggleWithItsStateAndIsDrawnFilledWhenOn() {
        val s = strip()
        s.toolbarItems = listOf(ToolbarItem(5, "Incognito", R.drawable.ic_tb_incognito, checked = false))
        relayout(s, 360)
        val off = node(s, 100)!!
        assertEquals("android.widget.ToggleButton", off.className.toString())
        assertTrue(off.isCheckable)
        assertFalse(off.isChecked)
        val offPicture = picture(s)
        val pill = bounds(s, 100)
        s.toolbarItems = listOf(ToolbarItem(5, "Incognito", R.drawable.ic_tb_incognito, checked = true))
        relayout(s, 360)
        assertTrue(node(s, 100)!!.isChecked)
        assertEquals(pill, bounds(s, 100), "the same place")
        val onPicture = picture(s)
        // off, the pill has the plain button fill; on, the accent fill
        fun count(b: Bitmap, colour: Int): Int {
            var n = 0
            for (y in 0 until b.height) for (x in 0 until b.width) if (b.getPixel(x, y) == colour) n++
            return n
        }
        assertNotEquals(theme.accentKeyFill, theme.specialKeyFill)
        assertEquals(0, count(offPicture, theme.accentKeyFill), "off: no accent")
        assertTrue(count(onPicture, theme.accentKeyFill) > 200, "on: filled with the accent")
        assertTrue(count(offPicture, theme.specialKeyFill) > 200, "off: the plain fill")
        // a plain button is not a toggle
        s.toolbarItems = items
        relayout(s, 360)
        assertFalse(node(s, 100)!!.isCheckable)
    }

    @Test
    fun withSuggestionsTheyStillPickAsBefore() {
        val s = strip()
        s.toolbarItems = items
        s.setCandidates(words)
        relayout(s, 360)
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        // the three slots to the right of the toggle
        val slot0 = bounds(s, 0)
        tap(s, slot0.exactCenterX())
        tap(s, bounds(s, 1).exactCenterX())
        tap(s, bounds(s, 2).exactCenterX())
        assertEquals(listOf(0, 1, 2), picked)
        assertTrue(slot0.left >= bounds(s, 20).right, "the slots start after the toggle")
    }

    @Test
    fun theToggleOpensAndClosesTheButtonsOverTheSuggestions() {
        val s = strip()
        s.toolbarItems = items
        s.setCandidates(words)
        relayout(s, 360)
        var toggles = 0
        s.onToolbarToggle = { toggles++ }
        tapCentre(s, bounds(s, 20))
        assertEquals(1, toggles)
        s.toolbarOpen = true
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        tapCentre(s, bounds(s, 100))
        assertEquals(listOf(1), got)
        assertEquals(emptyList(), picked, "the suggestions are covered while the buttons are open")
        assertEquals(activity.getString(R.string.toolbar_close), node(s, 20)!!.contentDescription.toString())
        tapCentre(s, bounds(s, 20))
        assertEquals(2, toggles)
    }

    @Test
    fun theToggleIsNotThereWithoutAToolbar() {
        val s = strip()
        s.setCandidates(words)
        relayout(s, 360)
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        tap(s, 20f)
        tap(s, 180f)
        tap(s, 340f)
        assertEquals(listOf(0, 1, 2), picked, "three equal slots across the whole row, as before")
    }

    @Test
    fun theIncognitoMarkerIsStillShownWithoutSuggestions() {
        val s = strip()
        s.incognito = true
        assertTrue(inked(s) > 50)
        s.toolbarItems = items
        relayout(s, 360)
        val withButtons = inked(s)
        s.incognito = false
        assertTrue(withButtons > inked(s), "the marker is drawn beside the buttons too")
    }

    // ---- Undo chip ----

    @Test
    fun theUndoChipTakesTheRightEndAndReportsATap() {
        val s = strip()
        s.setCandidates(words)
        s.showUndo("Undo", "Undo: put back the deleted word")
        relayout(s, 360)
        var undone = 0
        s.onUndoChip = { undone++ }
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        tapCentre(s, bounds(s, 21))
        assertEquals(1, undone)
        assertEquals(emptyList(), picked)
        assertEquals("Undo: put back the deleted word", node(s, 21)!!.contentDescription.toString())
        // the first two suggestions stay
        tap(s, bounds(s, 0).exactCenterX())
        tap(s, bounds(s, 1).exactCenterX())
        assertEquals(listOf(0, 1), picked)
    }

    @Test
    fun theThirdSuggestionReturnsWhenTheChipGoes() {
        val s = strip()
        s.setCandidates(words)
        s.showUndo("Undo")
        s.showUndo(null)
        relayout(s, 360)
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        tap(s, 340f)
        assertEquals(listOf(2), picked)
        assertNull(s.undoLabel)
    }

    @Test
    fun theChipIsShownWithoutSuggestionsToo() {
        val s = strip()
        s.showUndo("Undo")
        relayout(s, 360)
        assertTrue(inked(s) > 300)
        var undone = 0
        s.onUndoChip = { undone++ }
        tapCentre(s, bounds(s, 21))
        assertEquals(1, undone)
    }

    // ---- emoji suggestions ----

    @Test
    fun aNarrowStripShowsOneEmojiChipAtTheRightEnd() {
        val s = strip(360)
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("❤️", "😍"), listOf("red heart", "smiling face with heart-eyes"))
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onEmojiSuggestion = { got += it }
        tapCentre(s, bounds(s, 30))
        assertEquals(listOf(0), got)
        assertTrue(bounds(s, 30).right > 330, "at the right end")
        assertTrue(bounds(s, 31).isEmpty || bounds(s, 31).width() == 0, "the second does not fit a narrow strip")
    }

    @Test
    fun aWideStripShowsTwo() {
        val s = strip(700)
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("❤️", "😍"), listOf("red heart", "heart eyes"))
        relayout(s, 700)
        val got = ArrayList<Int>()
        s.onEmojiSuggestion = { got += it }
        tapCentre(s, bounds(s, 30))
        tapCentre(s, bounds(s, 31))
        assertEquals(listOf(0, 1), got)
        assertTrue(bounds(s, 30).centerX() < bounds(s, 31).centerX(), "side by side (their tap areas may touch, they are wider than what is drawn)")
        assertEquals("heart eyes", node(s, 31)!!.contentDescription.toString())
    }

    @Test
    fun theTextSuggestionsKeepTheirPlaceAndPriority() {
        val s = strip(360)
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("🍕"))
        relayout(s, 360)
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        for (i in 0..2) tap(s, bounds(s, i).exactCenterX())
        assertEquals(listOf(0, 1, 2), picked)
        assertTrue(bounds(s, 2).right <= bounds(s, 30).centerX(), "the words end where the emoji chip begins")
    }

    @Test
    fun theEmojiChipDrawsSomething() {
        val s = strip(360)
        s.setCandidates(emptyList())
        val before = inked(s)
        s.setEmojiSuggestions(listOf("🍕"))
        relayout(s, 360)
        assertTrue(inked(s) > before)
    }

    @Test
    fun withoutSuggestionsAnEmojiChipSitsBesideTheButtons() {
        val s = strip(360)
        s.toolbarItems = items
        s.setEmojiSuggestions(listOf("🍕"))
        relayout(s, 360)
        assertTrue(bounds(s, 101).right <= bounds(s, 30).left, "the buttons do not run under the chip")
        val got = ArrayList<Int>()
        val tools = ArrayList<Int>()
        s.onEmojiSuggestion = { got += it }
        s.onToolbarItem = { tools += it }
        tapCentre(s, bounds(s, 30))
        tapCentre(s, bounds(s, 101))
        assertEquals(listOf(0), got)
        assertEquals(listOf(2), tools)
    }

    @Test
    fun theUndoChipTakesTheEmojiChipsPlace() {
        val s = strip(360)
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("🍕"))
        s.showUndo("Undo")
        relayout(s, 360)
        val got = ArrayList<Int>()
        var undone = 0
        s.onEmojiSuggestion = { got += it }
        s.onUndoChip = { undone++ }
        tapCentre(s, bounds(s, 21))
        assertEquals(1, undone)
        assertEquals(emptyList(), got)
        s.showUndo(null)
        relayout(s, 360)
        tapCentre(s, bounds(s, 30))
        assertEquals(listOf(0), got, "it is back when the Undo chip goes")
    }

    @Test
    fun whileTheToolbarIsOpenOverSuggestionsNoEmojiChipIsShown() {
        val s = strip(360)
        s.toolbarItems = items
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("🍕"))
        s.toolbarOpen = true
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onEmojiSuggestion = { got += it }
        tap(s, 340f)
        assertEquals(emptyList(), got)
        assertEquals(0, bounds(s, 30).width())
    }

    @Test
    fun clearingTheEmojiSuggestionsGivesTheWholeRowBack() {
        val s = strip(360)
        s.setCandidates(words)
        relayout(s, 360)
        val before = bounds(s, 2)
        s.setEmojiSuggestions(listOf("🍕"))
        relayout(s, 360)
        assertNotEquals(before, bounds(s, 2))
        s.setEmojiSuggestions(emptyList())
        relayout(s, 360)
        assertEquals(before, bounds(s, 2))
    }

    @Test
    fun theEmojiChipsAreReadWithTheirOwnDescription() {
        val s = strip(360)
        s.setCandidates(words)
        s.setEmojiSuggestions(listOf("🍕"), listOf("Insert emoji: pizza"))
        relayout(s, 360)
        assertEquals("Insert emoji: pizza", node(s, 30)!!.contentDescription.toString())
        val got = ArrayList<Int>()
        s.onEmojiSuggestion = { got += it }
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        assertTrue(provider.performAction(30, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf(0), got)
    }

    // ---- emoji search row ----

    private val search = StripSearch("pi", listOf("🍕", "🥧", "🍍", "🥒", "🐖", "🦜", "🎹", "🏴", "🔍", "📍", "🧷", "💸"), List(12) { "name $it" }, "Search emoji", "Nothing found")

    @Test
    fun theSearchRowShowsTheQueryAndTheResultsAndTheyAreTappable() {
        val s = strip(360)
        s.setSearch(search)
        relayout(s, 360)
        assertTrue(inked(s) > 800)
        val got = ArrayList<Int>()
        s.onSearchResult = { got += it }
        tapCentre(s, bounds(s, 1000))
        tapCentre(s, bounds(s, 1001))
        assertEquals(listOf(0, 1), got)
        assertEquals("name 0", node(s, 1000)!!.contentDescription.toString())
    }

    @Test
    fun theSearchRowHasAWayBack() {
        val s = strip(360)
        s.setSearch(search)
        relayout(s, 360)
        var back = 0
        s.onSearchBack = { back++ }
        tapCentre(s, bounds(s, 22))
        assertEquals(1, back)
        assertEquals(activity.getString(R.string.emoji_search_back), node(s, 22)!!.contentDescription.toString())
    }

    @Test
    fun theResultsScrollSidewaysWithoutPickingAndAnEmptyResultSaysSo() {
        val s = strip(360)
        s.setSearch(search)
        relayout(s, 360)
        val got = ArrayList<Int>()
        s.onSearchResult = { got += it }
        val t = SystemClock.uptimeMillis()
        for ((action, x) in listOf(MotionEvent.ACTION_DOWN to 300f, MotionEvent.ACTION_MOVE to 250f, MotionEvent.ACTION_MOVE to 150f, MotionEvent.ACTION_UP to 150f)) {
            val e = MotionEvent.obtain(t, t + 10, action, x, 22f, 0)
            s.dispatchTouchEvent(e)
            e.recycle()
        }
        assertEquals(emptyList(), got)
        s.setSearch(StripSearch("zzzz", emptyList(), emptyList(), "Search emoji", "Nothing found"))
        relayout(s, 360)
        assertTrue(inked(s) > 300)
    }

    @Test
    fun leavingTheSearchBringsBackTheRow() {
        val s = strip(360)
        s.toolbarItems = items
        s.setSearch(search)
        s.setSearch(null)
        relayout(s, 360)
        assertNull(s.search)
        val got = ArrayList<Int>()
        s.onToolbarItem = { got += it }
        tapCentre(s, bounds(s, 100))
        assertEquals(listOf(1), got)
    }

    // ---- the toggle costs the words nothing, tap areas, right to left ----

    @Test
    fun theSuggestionSlotsKeepTheirWidthWhenTheToggleIsThere() {
        val plain = strip(360)
        plain.setCandidates(words)
        relayout(plain, 360)
        val withToolbar = strip(360)
        withToolbar.toolbarItems = items
        withToolbar.setCandidates(words)
        relayout(withToolbar, 360)
        // the second and third slot are exactly where they were, and so are the right edge and the divider of the first
        assertEquals(bounds(plain, 1), bounds(withToolbar, 1))
        assertEquals(bounds(plain, 2), bounds(withToolbar, 2))
        assertEquals(bounds(plain, 0).right, bounds(withToolbar, 0).right)
        // only the toggle's own tap area is taken from the first one
        assertEquals(bounds(withToolbar, 20).right, bounds(withToolbar, 0).left)
        val picked = ArrayList<Int>()
        withToolbar.onCandidateClick = { picked += it }
        for (i in 0..2) tap(withToolbar, bounds(withToolbar, i).exactCenterX())
        assertEquals(listOf(0, 1, 2), picked)
    }

    @Test
    fun withoutAToolbarNothingMovesAtAll() {
        val a = strip(360)
        a.setCandidates(words)
        relayout(a, 360)
        for (i in 0..2) assertEquals(Rect(i * 120, 0, (i + 1) * 120, a.height), bounds(a, i))
        val picked = ArrayList<Int>()
        a.onCandidateClick = { picked += it }
        tap(a, 24f) // where the toggle would be: with no toolbar this is the first suggestion
        assertEquals(listOf(0), picked)
    }

    @Test
    fun everyTapAreaIsAsTallAsTheRowAndAtLeastFortyEightWide() {
        val idle = strip(360)
        idle.toolbarItems = items
        relayout(idle, 360)
        for (id in listOf(100, 101)) {
            val r = bounds(idle, id)
            assertEquals(idle.height, r.height(), "pill $id")
            assertTrue(r.width() >= 48, "pill $id is ${r.width()} wide")
        }
        val withWords = strip(360)
        withWords.toolbarItems = items
        withWords.setCandidates(words)
        withWords.setEmojiSuggestions(listOf("🍕"))
        relayout(withWords, 360)
        for (id in listOf(20, 30)) {
            val r = bounds(withWords, id)
            assertEquals(withWords.height, r.height(), "target $id")
            assertTrue(r.width() >= 48, "target $id is ${r.width()} wide")
        }
        withWords.showUndo("Undo")
        relayout(withWords, 360)
        val chip = bounds(withWords, 21)
        assertEquals(withWords.height, chip.height())
        assertTrue(chip.width() >= 48)
        // a tap just beside what is drawn still counts: the toggle is drawn 36 wide from x = 6
        val hits = ArrayList<Int>()
        withWords.onToolbarToggle = { hits += 1 }
        tap(withWords, 45f, 3f)
        assertEquals(listOf(1), hits)
    }

    @Test
    fun aRightToLeftRowMirrorsTheToggleThePillsAndTheChips() {
        val w = 360
        val idle = strip(w)
        idle.toolbarItems = items
        idle.rtl = true
        relayout(idle, w)
        assertTrue(bounds(idle, 100).centerX() > bounds(idle, 101).centerX(), "the first button is at the right")
        assertTrue(bounds(idle, 100).right > w - 20)

        val s = strip(w)
        s.toolbarItems = items
        s.rtl = true
        s.setCandidates(words)
        relayout(s, w)
        assertEquals(w, bounds(s, 20).right, "the toggle is at the right end")
        // the three slots are where they were, the toggle sits over the last one
        assertEquals(Rect(0, 0, 120, s.height), bounds(s, 0))
        assertEquals(Rect(120, 0, 240, s.height), bounds(s, 1))
        assertEquals(bounds(s, 20).left, bounds(s, 2).right)
        val picked = ArrayList<Int>()
        s.onCandidateClick = { picked += it }
        for (i in 0..2) tap(s, bounds(s, i).exactCenterX())
        assertEquals(listOf(0, 1, 2), picked)

        // an emoji chip and the Undo chip are at the left end, and no word is taken away
        s.setEmojiSuggestions(listOf("🍕"))
        relayout(s, w)
        assertTrue(bounds(s, 30).left < 20)
        s.setEmojiSuggestions(emptyList())
        s.showUndo("Undo")
        relayout(s, w)
        assertTrue(bounds(s, 21).left < 20, "the Undo chip is at the left end")
        val again = ArrayList<Int>()
        s.onCandidateClick = { again += it }
        for (i in 0..2) tap(s, bounds(s, i).exactCenterX())
        assertEquals(listOf(0, 1, 2), again)
    }

    @Test
    fun theStripDoesNotChangeItsToolbarIconTintWhileDrawing() {
        // no setTint in onDraw: drawing twice gives the same picture and touches nothing
        val s = strip(360)
        s.toolbarItems = items
        relayout(s, 360)
        assertEquals(inked(s), inked(s))
    }
}
