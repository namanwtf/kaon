package io.github.namanwtf.kaon.keyboard.emoji

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The emoji panel as a view: taps, scrolling, the tone popup, backspace, right to left, screen readers and drawing. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EmojiPanelViewTest {
    private val list = EmojiTestSupport.realList()
    private lateinit var activity: Activity
    private lateinit var panel: EmojiPanelView
    private val log = ArrayList<String>()
    private var density = 1f

    private val listener = object : EmojiPanelView.Listener {
        override fun onEmoji(item: EmojiItem, section: EmojiSection) { log += "emoji ${item.display}" }
        override fun onRemoveRecent(item: EmojiItem) { log += "remove ${item.display}" }
        override fun onTone(item: EmojiItem, tone: Int) { log += "tone ${item.display} $tone" }
        override fun onBackspace(repeatCount: Int) { log += "back $repeatCount" }
        override fun onClose() { log += "close" }
        override fun onSearch() { log += "search" }
    }

    /** Stands in for the keyboard view the panel takes its height from. */
    private fun fixedHeight(h: Int): View = object : View(activity) {
        override fun onMeasure(w: Int, hh: Int) = setMeasuredDimension(MeasureSpec.getSize(w), h)
    }

    private fun sections(withRecents: List<String> = emptyList()): List<EmojiSection> {
        val out = ArrayList<EmojiSection>()
        if (withRecents.isNotEmpty()) out += EmojiSection(EmojiSection.RECENTS_KEY, "Recent", "🕒", withRecents.map { EmojiItem(it, list.find(it)) }, isRecents = true)
        for (c in EmojiCategory.entries) out += EmojiSection(c.ordinal, c.id, c.tabGlyph, list.inCategory(c).take(40).map { EmojiItem(it.text, it) })
        return out
    }

    private fun build(w: Int = 480, h: Int = 300, rtl: Boolean = false, recents: List<String> = emptyList()) {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        density = activity.resources.displayMetrics.density
        panel = EmojiPanelView(activity)
        panel.sizeSource = fixedHeight(h)
        panel.listener = listener
        panel.rtl = rtl
        panel.setTheme(KeyboardThemes.kaonDark())
        activity.setContentView(panel, android.widget.FrameLayout.LayoutParams(w, h)) // so that the timers of a long press and of the repeat run
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        panel.layout(0, 0, w, panel.measuredHeight)
        panel.setSections(sections(recents))
    }

    @Before
    fun setUp() {
        log.clear()
    }

    private fun touch(action: Int, x: Float, y: Float, downAt: Long, at: Long) {
        val e = MotionEvent.obtain(downAt, at, action, x, y, 0)
        panel.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, x, y, t, t)
        touch(MotionEvent.ACTION_UP, x, y, t, t + 40)
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Lets a scroll animation run to its end. */
    private fun settle() {
        repeat(30) {
            idle(30)
            panel.computeScroll()
        }
    }

    // the first cell of the first section, with the default size: tabs 46 px, title 28 px, cells 48 px
    private val firstCellX get() = 24f * density
    private val firstCellY get() = (46f + 28f + 24f) * density

    @Test
    fun aTapOnAnEmojiReportsIt() {
        build()
        tap(firstCellX, firstCellY)
        assertEquals(listOf("emoji 😀"), log)
    }

    @Test
    fun aTapBetweenCellsOnATitleOrOnNothingReportsNothing() {
        build()
        tap(firstCellX, (46f + 10f) * density) // the title
        assertEquals(emptyList(), log)
    }

    @Test
    fun theBottomRowHasTheWayBackSearchAndBackspace() {
        build()
        val y = 300f - 20f
        tap(30f, y)
        tap(240f, y)
        tap(440f, y)
        assertEquals(listOf("close", "search", "back 0"), log)
    }

    @Test
    fun holdingBackspaceRepeats() {
        build()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, 440f, 280f, t, t)
        idle(700)
        touch(MotionEvent.ACTION_UP, 440f, 280f, t, t + 700)
        assertEquals("back 0", log.first())
        assertTrue(log.size >= 5, "repeated while held: $log")
        val before = log.size
        idle(300)
        assertEquals(before, log.size, "it stops when the finger lifts")
    }

    @Test
    fun aTabScrollsToItsCategory() {
        build()
        assertEquals(0, panel.currentSection())
        val tabW = 480f / 9
        tap(tabW * 3 + 5f, 20f) // animals
        settle()
        assertEquals(3, panel.currentSection())
        tap(tabW * 8 + 5f, 20f)
        settle()
        assertEquals(8, panel.currentSection())
    }

    /** A frame drawn in the very millisecond of the tap (the jump has not moved yet) does not stop the jump at the top. */
    @Test
    fun aTabsJumpFromTheTopIsNotStoppedByItsFirstFrame() {
        build()
        val tabW = 480f / 9
        tap(tabW * 3 + 5f, 20f) // animals
        panel.computeScroll()
        settle()
        assertEquals(3, panel.currentSection())
    }

    @Test
    fun recentsGetATabAndComeFirst() {
        build(recents = listOf("🍕"))
        assertEquals(0, panel.currentSection())
        tap(firstCellX, firstCellY)
        assertEquals(listOf("emoji 🍕"), log)
    }

    @Test
    fun draggingScrollsAndDoesNotPick() {
        build()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, 100f, 200f, t, t)
        touch(MotionEvent.ACTION_MOVE, 100f, 150f, t, t + 20)
        touch(MotionEvent.ACTION_MOVE, 100f, 90f, t, t + 40)
        touch(MotionEvent.ACTION_UP, 100f, 90f, t, t + 60)
        assertTrue(panel.scrollOffset > 0f)
        assertEquals(emptyList(), log)
    }

    @Test
    fun scrollingStaysInsideTheContent() {
        build()
        panel.scrollOffset = 1e9f
        val max = panel.scrollOffset
        assertTrue(max > 0f && max < 1e6f)
        panel.scrollOffset = -5f
        assertEquals(0f, panel.scrollOffset)
    }

    @Test
    fun theScrollPositionCanBeCarriedToARebuiltPanel() {
        build()
        panel.scrollOffset = 300f
        val carried = panel.scrollOffset
        build()
        panel.scrollOffset = carried
        assertEquals(carried, panel.scrollOffset)
    }

    // ---- skin tones ----

    private fun toPeople() {
        panel.scrollToSection(1, animate = false) // people start with the waving hand
    }

    @Test
    fun holdingAnEmojiWithSkinTonesOpensTheRowAndSlidingChoosesOne() {
        build()
        toPeople()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        // six forms in a row above the cell, 48 px each; the fourth form is the third tone
        touch(MotionEvent.ACTION_MOVE, 3 * 48f + 24f, 48f, t, t + 520)
        touch(MotionEvent.ACTION_UP, 3 * 48f + 24f, 48f, t, t + 540)
        assertEquals(listOf("tone 👋 2"), log)
    }

    @Test
    fun liftingOutsideThePopupClosesItWithoutChoosing() {
        build()
        toPeople()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        touch(MotionEvent.ACTION_MOVE, 400f, 250f, t, t + 520)
        touch(MotionEvent.ACTION_UP, 400f, 250f, t, t + 540)
        assertEquals(emptyList(), log)
    }

    @Test
    fun theFirstFormOfThePopupIsThePlainEmoji() {
        build()
        toPeople()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        touch(MotionEvent.ACTION_MOVE, 24f, 48f, t, t + 520)
        touch(MotionEvent.ACTION_UP, 24f, 48f, t, t + 540)
        assertEquals(listOf("tone 👋 -1"), log)
    }

    @Test
    fun whenTheFontLacksTheTonesHoldingJustPicksTheEmoji() {
        build()
        panel.tonesAvailable = { false }
        toPeople()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        touch(MotionEvent.ACTION_UP, firstCellX, firstCellY, t, t + 520)
        assertEquals(listOf("emoji 👋"), log)
    }

    @Test
    fun holdingARecentRemovesItAndDoesNotPickIt() {
        build(recents = listOf("🍕"))
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        touch(MotionEvent.ACTION_UP, firstCellX, firstCellY, t, t + 520)
        assertEquals(listOf("remove 🍕"), log)
    }

    @Test
    fun theToneRowShowsWhatTheFontCanDraw() {
        build()
        panel.toneText = { e, t -> "T$t" + e.text }
        toPeople()
        val t = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, firstCellX, firstCellY, t, t)
        idle(500)
        // drawing it must not fail
        panel.draw(Canvas(Bitmap.createBitmap(480, 300, Bitmap.Config.ARGB_8888)))
        touch(MotionEvent.ACTION_CANCEL, 0f, 0f, t, t + 520)
        assertEquals(emptyList(), log)
    }

    // ---- right to left ----

    @Test
    fun inRightToLeftTheColumnsTabsAndKeysAreMirrored() {
        build(rtl = true)
        // the left-most cell of a row of ten is its tenth emoji
        tap(24f, firstCellY)
        assertEquals(listOf("emoji ${list.inCategory(EmojiCategory.SMILEYS)[9].text}"), log)
        log.clear()
        // the way back is at the right, backspace at the left
        tap(440f, 280f)
        tap(30f, 280f)
        assertEquals(listOf("close", "back 0"), log)
        log.clear()
        // the first tab is at the right
        panel.scrollToSection(3, animate = false)
        tap(480f - 20f, 20f)
        settle()
        assertEquals(0, panel.currentSection())
    }

    // ---- sizes ----

    @Test
    fun thePanelTakesTheHeightOfTheViewItReplaces() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val keys = object : View(activity) {
            override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), 333)
        }
        val p = EmojiPanelView(activity)
        p.sizeSource = keys
        p.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        assertEquals(333, p.measuredHeight)
        assertEquals(700, p.measuredWidth)
    }

    @Test
    fun aWideLandscapePanelHasMoreColumnsAndStillWorks() {
        build(w = 1400, h = 200)
        panel.draw(Canvas(Bitmap.createBitmap(1400, 200, Bitmap.Config.ARGB_8888)))
        tap(10f, 120f)
        assertTrue(log.size <= 1)
        tap(1380f, 190f)
        assertTrue("back 0" in log)
    }

    // ---- drawing ----

    @Test
    fun thePanelIsNotBlank() {
        build()
        val bmp = Bitmap.createBitmap(480, panel.measuredHeight, Bitmap.Config.ARGB_8888)
        panel.draw(Canvas(bmp))
        val bg = KeyboardThemes.kaonDark().background
        var other = 0
        for (y in 0 until bmp.height step 2) for (x in 0 until bmp.width step 2) if (bmp.getPixel(x, y) != bg) other++
        assertTrue(other > 500, "only $other pixels differ from the background")
    }

    @Test
    fun whileLoadingThePlaceholderIsShown() {
        build()
        panel.setSections(emptyList())
        panel.placeholder = "Loading"
        val bmp = Bitmap.createBitmap(480, panel.measuredHeight, Bitmap.Config.ARGB_8888)
        panel.draw(Canvas(bmp))
        assertEquals(-1, panel.currentSection())
    }

    // ---- screen readers ----

    private fun node(id: Int): AccessibilityNodeInfoCompat {
        val provider = ViewCompat.getAccessibilityDelegate(panel)!!.getAccessibilityNodeProvider(panel)!!
        val info = provider.createAccessibilityNodeInfo(id)
        assertNotNull(info, "no virtual view $id")
        return info
    }

    private fun cellId(section: Int, item: Int) = 1000 + section * 4096 + item

    @Test
    fun everyCellIsReadByItsName() {
        build()
        assertEquals("grinning face", node(cellId(0, 0)).contentDescription.toString())
    }

    @Test
    fun tabsAndKeysAreReadAndActivatable() {
        build()
        assertEquals("smileys", node(0).contentDescription.toString())
        assertEquals(activity.getString(R.string.emoji_back_to_letters), node(200).contentDescription.toString())
        assertEquals(activity.getString(R.string.emoji_search_button), node(201).contentDescription.toString())
        assertEquals(activity.getString(R.string.emoji_delete), node(202).contentDescription.toString())
        val provider = ViewCompat.getAccessibilityDelegate(panel)!!.getAccessibilityNodeProvider(panel)!!
        assertTrue(provider.performAction(200, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(provider.performAction(201, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(provider.performAction(202, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(provider.performAction(cellId(0, 0), AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf("close", "search", "back 0", "emoji 😀"), log)
    }

    @Test
    fun aTabCanBeActivatedByAScreenReader() {
        build()
        val provider = ViewCompat.getAccessibilityDelegate(panel)!!.getAccessibilityNodeProvider(panel)!!
        assertTrue(provider.performAction(4, AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(4, panel.currentSection())
    }

    @Test
    fun anEmojiWithSkinTonesOffersToneActionsAndARecentOffersRemoval() {
        build(recents = listOf("👋"))
        val recent = node(cellId(0, 0))
        assertTrue(recent.actionList.any { it.id == R.id.emoji_action_remove })
        val wave = node(cellId(2, 0)) // recents, smileys, then people
        assertEquals("waving hand", wave.contentDescription.toString())
        for (id in intArrayOf(R.id.emoji_action_tone_0, R.id.emoji_action_tone_3, R.id.emoji_action_tone_5)) {
            assertTrue(wave.actionList.any { it.id == id }, "missing tone action")
        }
        val provider = ViewCompat.getAccessibilityDelegate(panel)!!.getAccessibilityNodeProvider(panel)!!
        assertTrue(provider.performAction(cellId(2, 0), R.id.emoji_action_tone_3, null))
        assertTrue(provider.performAction(cellId(0, 0), R.id.emoji_action_remove, null))
        assertEquals(listOf("tone 👋 2", "remove 👋"), log)
    }

    @Test
    fun aChosenToneIsSpokenWithTheEmoji() {
        val e = list.find("👋")!!
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        panel = EmojiPanelView(activity)
        panel.sizeSource = fixedHeight(300)
        panel.listener = listener
        panel.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        panel.layout(0, 0, 480, panel.measuredHeight)
        panel.setSections(listOf(EmojiSection(0, "People", "👋", listOf(EmojiItem(e.tones!![2], e, 2)))))
        assertEquals("waving hand, medium skin tone", node(cellId(0, 0)).contentDescription.toString())
    }

    @Test
    fun theTabInTheMiddleOfTheListIsMarkedAsSelected() {
        build()
        panel.scrollToSection(2, animate = false)
        assertTrue(node(2).isSelected)
        assertFalse(node(0).isSelected)
    }

    @Test
    fun aKaomojiIsReadAsAKaomojiOfItsGroupAndTheGroupTitlesAreHeadings() {
        build()
        val joy = EmojiSection(EmojiSection.KAOMOJI_KEY, "Joy", Kaomoji.TAB, listOf("(^‿^)", "(•̀ᴗ•́)و", "ヽ(°〇°)ﾉ").map { EmojiItem(it, null) }, span = 3, isText = true)
        val sad = EmojiSection(EmojiSection.KAOMOJI_KEY + 1, "Sad", "", listOf("(╥_╥)").map { EmojiItem(it, null) }, span = 3, isText = true)
        panel.setSections(listOf(joy, sad))
        assertEquals(activity.getString(R.string.emoji_kaomoji_description, "Joy", 2, 3), node(cellId(0, 1)).contentDescription.toString())
        assertEquals("Kaomoji, Sad, 1 of 1", node(cellId(1, 0)).contentDescription.toString())
        val provider = ViewCompat.getAccessibilityDelegate(panel)!!.getAccessibilityNodeProvider(panel)!!
        assertTrue(provider.performAction(cellId(0, 1), AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf("emoji (•̀ᴗ•́)و"), log)
        // the titles: headings, read by name, not buttons
        val title = node(300)
        assertTrue(title.isHeading)
        assertEquals("Joy", title.contentDescription.toString())
        assertFalse(title.isClickable)
        val r = Rect()
        title.getBoundsInParent(r)
        assertTrue(r.height() > 0 && r.width() > 0)
        // and they are among the views a screen reader walks, before their kaomoji
        val visible = panel.virtualViewsForTest()
        assertTrue(visible.indexOf(300) in 0 until visible.indexOf(cellId(0, 0)), "$visible")
        // an emoji category title stays as it was: not a virtual view
        build()
        assertFalse(panel.virtualViewsForTest().any { it in 300 until 1000 })
    }
}
