package io.github.namanwtf.kaon.ime

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The owner reported "on top suggestion bar it doesn't suggest emoji's yet" on 0.1.7. This checks, with the real view bounds
 * and the drawn pixels, that the emoji of a suggestion are on the 0.1.7 bar, visible, inside it and tappable, beside the words
 * and the mic, without hiding the top word: on the outer screen (411 dp) and the inner one (673 dp) of the foldable, in a
 * right-to-left row, with the copied-text chip, and with next words after a space. 0.1.7 passed all of these unchanged: the
 * chips were there, only rare (see EmojiReplayTest for how rare).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EmojiStripOnScreenTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var ic: BaseInputConnection
    private val oldExecutor = EmojiHooks.executorFactory
    private val oldProbe = EmojiHooks.probeFactory

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val density get() = app.resources.displayMetrics.density

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        EmojiHooks.executorFactory = { EmojiTestSupport.direct }
        EmojiHooks.probeFactory = { EmojiTestSupport.FakeProbe() }
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        EmojiHooks.executorFactory = oldExecutor
        EmojiHooks.probeFactory = oldProbe
    }

    /** The 0.1.7 defaults: toolbar off, the mic on the bar, the emoji key on the bottom row. */
    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        ic = BaseInputConnection(root, true)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                }
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; fieldId = 9; packageName = "chat.app" }, false)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun typeText(s: String) {
        for (ch in s) {
            if (ch == ' ') keyboard.listener!!.onSpace() else keyboard.listener!!.onText(ch.toString(), KeyDef.text(KeyType.TEXT, ch.toString()), false)
            idle()
        }
    }

    private fun text(): String = ic.getTextBeforeCursor(200, 0).toString()

    private fun layout(v: View) {
        val w = app.resources.displayMetrics.widthPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun bounds(v: View, id: Int): Rect {
        val provider = ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!
        val r = Rect()
        provider.createAccessibilityNodeInfo(id)!!.getBoundsInParent(r)
        return r
    }

    private fun label(v: View, id: Int): String {
        val provider = ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!
        return provider.createAccessibilityNodeInfo(id)!!.contentDescription?.toString() ?: ""
    }

    private fun tap(v: View, r: Rect) {
        val t = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 30)) {
            val e = MotionEvent.obtain(t, at, action, r.exactCenterX(), r.exactCenterY(), 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        idle()
    }

    /** Pixels inside [r] of the drawn strip that are not its background: something is painted there. */
    private fun ink(s: SuggestionStripView, r: Rect, background: Int): Int {
        val bmp = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888)
        s.draw(Canvas(bmp))
        var n = 0
        for (y in maxOf(0, r.top) until minOf(s.height, r.bottom)) for (x in maxOf(0, r.left) until minOf(s.width, r.right)) if (bmp.getPixel(x, y) != background) n++
        return n
    }

    private fun overlap(a: Rect, b: Rect) = a.width() > 0 && b.width() > 0 && a.left < b.right && b.left < a.right

    /**
     * Everything on the row, by its tap area: the emoji chips beside the words and the mic, inside the bar, the top word not
     * covered and wide enough to read.
     */
    private fun checkRow(s: SuggestionStripView, emojiCount: Int, rtl: Boolean = false) {
        val w = s.width
        val emoji = (0 until emojiCount).map { bounds(s, ID_EMOJI + it) }
        val mic = bounds(s, ID_MIC)
        val top = bounds(s, 0)
        for (e in emoji) {
            assertTrue(e.width() >= (47 * density).toInt(), "an emoji tap area of at least 48 dp: $e")
            assertTrue(e.left >= 0 && e.right <= w, "the emoji chip is inside the bar: $e of $w")
            assertTrue(!overlap(e, mic), "the emoji chip is clear of the mic: $e / $mic")
            // the slots end where the chips start (the 48 dp tap area may reach a pixel or two over the gap)
            assertTrue(!overlap(Rect(e).apply { inset((2 * density).toInt(), 0) }, top), "the emoji chip covers the top word: $e / $top")
        }
        if (s.micShown) assertTrue(mic.width() > 0 && (if (rtl) mic.left == 0 else mic.right == w), "the mic keeps the end of the bar: $mic")
        assertTrue(top.width() >= (64 * density).toInt(), "the top word keeps a readable slot: $top")
        if (emojiCount > 0) {
            val e0 = emoji[0]
            assertTrue(if (rtl) e0.centerX() < top.centerX() else e0.centerX() > top.centerX(), "the emoji come after the words")
        }
    }

    // ---- the real service, 0.1.7 defaults, real emoji data ----

    private fun serviceShowsAndInsertsTheEmoji() {
        startService()
        assertTrue(strip.micShown, "0.1.7 default: the mic on the bar")
        typeText("pizza")
        layout(root)
        val e = bounds(strip, ID_EMOJI)
        assertTrue(e.width() > 0, "an emoji chip on the bar for pizza")
        assertTrue(label(strip, ID_EMOJI).contains("🍕") || label(strip, ID_EMOJI).contains("pizza"), label(strip, ID_EMOJI))
        checkRow(strip, 1)
        assertTrue(ink(strip, e, KeyboardThemes.kaonDark().stripBackground) > 100 || ink(strip, e, 0) > 100, "the chip is drawn")
        // the whole window too (the strip must not be painted over by the keys)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val stripBmp = Bitmap.createBitmap(strip.width, strip.height, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(stripBmp))
        var same = 0
        var total = 0
        for (y in e.top until e.bottom) for (x in e.left until e.right) {
            total++
            if (bmp.getPixel(strip.left + x, strip.top + y) == stripBmp.getPixel(x, y)) same++
        }
        assertTrue(same * 10 >= total * 9, "the chip shows in the whole window as drawn: $same of $total")
        tap(strip, e)
        assertEquals("pizza 🍕 ", text())
        // a phrase, on the same bar
        typeText("happy birthday")
        layout(root)
        assertTrue(bounds(strip, ID_EMOJI).width() > 0)
        tap(strip, bounds(strip, ID_EMOJI))
        assertTrue(text().endsWith("happy birthday 🎂 "), text())
    }

    @Test
    fun outerScreenShowsTheEmojiBesideTheWordsAndTheMic() = serviceShowsAndInsertsTheEmoji()

    @Test
    @Config(qualifiers = "w673dp-h841dp-xxhdpi")
    fun innerScreenShowsTheEmojiBesideTheWordsAndTheMic() {
        serviceShowsAndInsertsTheEmoji()
    }

    @Test
    fun afterASpaceTheEmojiSitsBesideTheNextWords() {
        startService()
        typeText("thank ")
        layout(root)
        assertTrue(label(strip, 0).contains("you"), "next words after a space: ${label(strip, 0)}")
        val e = bounds(strip, ID_EMOJI)
        assertTrue(e.width() > 0, "the emoji of \"thank\" after its space, beside the next words")
        checkRow(strip, 1)
    }

    // ---- the bar alone: right to left, the copied-text chip, next words, two emoji on a wide bar ----

    private fun bar(widthDp: Int, rtl: Boolean, clip: Boolean, next: Boolean, emoji: List<String>): SuggestionStripView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        s.setTheme(KeyboardThemes.kaonDark())
        val w = (widthDp * activity.resources.displayMetrics.density).toInt()
        activity.setContentView(s, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT))
        s.micShown = true
        s.rtl = rtl
        s.setCandidates(
            if (next) listOf(Candidate("you", CandidateKind.NEXT_WORD), Candidate("so", CandidateKind.NEXT_WORD), Candidate("for", CandidateKind.NEXT_WORD))
            else listOf(Candidate("birthday", CandidateKind.TYPED), Candidate("birthdays", CandidateKind.COMPLETION), Candidate("birth", CandidateKind.COMPLETION)),
        )
        if (clip) s.setClip("See you at five")
        s.setEmojiSuggestions(emoji, emoji.map { "Insert emoji: $it" })
        s.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, w, s.measuredHeight)
        return s
    }

    @Test
    fun everyCombinationKeepsTheEmojiVisibleTheMicAndTheTopWord() {
        for (widthDp in listOf(411, 673)) for (rtl in listOf(false, true)) for (clip in listOf(false, true)) for (next in listOf(false, true)) {
            val two = listOf("🎂", "🎉")
            val s = bar(widthDp, rtl, clip, next, two)
            val shown = if (widthDp >= 520) 2 else 1
            val what = "width $widthDp dp, rtl $rtl, clip $clip, next words $next"
            for (i in 0 until shown) {
                val e = bounds(s, ID_EMOJI + i)
                assertTrue(e.width() > 0, "emoji $i not shown: $what")
                assertTrue(ink(s, e, KeyboardThemes.kaonDark().stripBackground) > 100, "emoji $i not drawn: $what")
                assertEquals("Insert emoji: ${two[i]}", label(s, ID_EMOJI + i), what)
            }
            assertEquals(0, bounds(s, ID_EMOJI + shown).width().coerceAtMost(if (shown == 2) 0 else Int.MAX_VALUE), what)
            checkRow(s, shown, rtl)
            if (clip) {
                val c = bounds(s, ID_CLIP)
                assertTrue(c.width() > 0, "the copied-text chip stays: $what")
                for (i in 0 until shown) assertTrue(!overlap(c, bounds(s, ID_EMOJI + i)), "the copied-text chip and the emoji overlap: $what")
            }
            var tapped = -1
            s.onEmojiSuggestion = { tapped = it }
            tap(s, bounds(s, ID_EMOJI))
            assertEquals(0, tapped, "the emoji chip takes a tap: $what")
            var word = -1
            s.onCandidateClick = { word = it }
            tap(s, bounds(s, 0))
            assertEquals(0, word, "the top word still takes a tap: $what")
        }
    }

    @Test
    fun theChipFollowsTheTheme() {
        val s = bar(411, rtl = false, clip = false, next = false, emoji = listOf("🎂"))
        val e = bounds(s, ID_EMOJI)
        val dark = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888).also { s.draw(Canvas(it)) }.getPixel(e.left + (10 * density).toInt(), e.centerY())
        s.setTheme(KeyboardThemes.kaonLight())
        val light = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888).also { s.draw(Canvas(it)) }.getPixel(e.left + (10 * density).toInt(), e.centerY())
        assertTrue(dark != light, "the chip's fill comes from the theme")
    }

    private companion object {
        /** The strip's accessibility ids (SuggestionStripView): the emoji chips, the mic, the copied-text chip. */
        const val ID_EMOJI = 30
        const val ID_MIC = 23
        const val ID_CLIP = 24
    }
}
