package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.DictationPhase
import io.github.namanwtf.kaon.dictation.DictationProblem
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import org.junit.After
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
import kotlin.test.assertTrue

/**
 * "Show a stop button while dictating" (after 0.1.32): the strip's mic becomes a stop button whose ring follows the voice, a
 * turning ring while the text is written, the mic key shows a stop square; drawn in code (no new image), in every theme and in
 * a right-to-left row, animated only while dictating and never with animations removed. Off: the pictures of 0.1.32.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class StopButtonTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    /** Android's animator duration scale ("Remove animations" is 0); a hidden static of ValueAnimator. */
    private fun durationScale(scale: Float) {
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }

    @After
    fun tearDown() {
        durationScale(1f)
    }

    private val themes: List<Pair<String, KeyboardTheme>> =
        listOf("light" to KeyboardThemes.kaonLight(), "dark" to KeyboardThemes.kaonDark(), "amoled" to KeyboardThemes.kaonDark(amoled = true))

    private fun strip(width: Int = 360, theme: KeyboardTheme = KeyboardThemes.kaonDark(), rtl: Boolean = false): SuggestionStripView {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        s.setTheme(theme)
        s.rtl = rtl
        activity.setContentView(s, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT))
        s.micShown = true
        s.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, width, s.measuredHeight)
        return s
    }

    private fun picture(v: View): Bitmap {
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun same(a: Bitmap, b: Bitmap) = a.sameAs(b)

    private fun micBounds(s: SuggestionStripView): Rect {
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        val r = Rect()
        provider.createAccessibilityNodeInfo(ID_MIC)!!.getBoundsInParent(r)
        return r
    }

    private fun describe(s: SuggestionStripView): String {
        val provider = ViewCompat.getAccessibilityDelegate(s)!!.getAccessibilityNodeProvider(s)!!
        return provider.createAccessibilityNodeInfo(ID_MIC)!!.contentDescription.toString()
    }

    // ---- the strip ----

    @Test
    fun offTheStripsMicIsThePictureOf0132WhateverThePhaseAndTheLevel() {
        for ((name, theme) in themes) {
            // 0.1.32's strip knew only micActive: that picture is the reference
            val reference = strip(theme = theme).also { it.micActive = true }
            val expected = picture(reference)
            val s = strip(theme = theme)
            s.micActive = true
            for (phase in DictationPhase.entries) {
                s.micPhase = phase
                s.setMicLevel(0.9f)
                looper.idleFor(Duration.ofMillis(100))
                assertTrue(same(expected, picture(s)), "$name $phase: off draws what 0.1.32 drew")
                assertEquals(activity.getString(R.string.key_mic_stop), describe(s), "$name $phase: as 0.1.32 said it")
            }
            assertEquals(0, s.micFrames, "$name: off, nothing animates")
        }
    }

    @Test
    fun onTheMicBecomesAStopSquareOnTheAccentWhileStartingAndRecording() {
        for ((name, theme) in themes) {
            for (rtl in listOf(false, true)) {
                val off = strip(theme = theme, rtl = rtl).also { it.micActive = true; it.micPhase = DictationPhase.LISTENING }
                val s = strip(theme = theme, rtl = rtl)
                s.stopButton = true
                s.micActive = true
                for (phase in listOf(DictationPhase.CONNECTING, DictationPhase.LISTENING)) {
                    s.micPhase = phase
                    val bmp = picture(s)
                    assertFalse(same(picture(off), bmp), "$name rtl=$rtl $phase: a stop button, not the filled microphone")
                    val r = micBounds(s)
                    if (rtl) assertEquals(0, r.left, "$name: at the start of a right-to-left row") else assertEquals(s.width, r.right)
                    // the square's middle is the button's ink, the edge of the button its accent fill
                    assertEquals(theme.accentKeyText, bmp.getPixel(r.centerX(), r.centerY()), "$name rtl=$rtl $phase: the stop square")
                    val d = (s.resources.displayMetrics.density * 15f).toInt()
                    assertEquals(theme.accentKeyFill, bmp.getPixel(r.centerX() + d, r.centerY()), "$name rtl=$rtl $phase: on the accent")
                    assertEquals(activity.getString(R.string.key_mic_stop), describe(s))
                }
            }
        }
    }

    @Test
    fun whileTheTextIsWrittenATurningRingAndATapCancels() {
        val s = strip()
        s.stopButton = true
        s.micActive = true
        s.micPhase = DictationPhase.LISTENING
        val recording = picture(s)
        s.micPhase = DictationPhase.WORKING
        val a = picture(s)
        assertFalse(same(recording, a), "not the stop square any more")
        assertEquals(activity.getString(R.string.key_mic_cancel), describe(s))
        looper.idleFor(Duration.ofMillis(300))
        assertFalse(same(a, picture(s)), "the ring turns")
        var taps = 0
        s.onMic = { taps++ }
        val r = micBounds(s)
        val t = android.os.SystemClock.uptimeMillis()
        for ((action, time) in listOf(android.view.MotionEvent.ACTION_DOWN to t, android.view.MotionEvent.ACTION_UP to t + 30)) {
            val e = android.view.MotionEvent.obtain(t, time, action, r.exactCenterX(), r.exactCenterY(), 0)
            s.dispatchTouchEvent(e)
            e.recycle()
        }
        assertEquals(1, taps, "the same entry point: the controller cancels while working")
        s.micActive = false
        s.micPhase = DictationPhase.IDLE
        assertEquals(activity.getString(R.string.strip_mic), describe(s))
    }

    @Test
    fun theRingFollowsTheVoiceLevel() {
        val s = strip()
        s.stopButton = true
        s.micActive = true
        s.micPhase = DictationPhase.LISTENING
        looper.idleFor(Duration.ofMillis(100))
        val quiet = picture(s)
        s.setMicLevel(1f)
        looper.idleFor(Duration.ofMillis(100))
        assertFalse(same(quiet, picture(s)), "a loud voice draws a bigger ring")
    }

    @Test
    fun itAnimatesOnlyWhileDictatingAndAtAbout30FramesASecond() {
        val s = strip()
        s.stopButton = true
        looper.idle()
        assertEquals(0, s.micFrames)
        s.micActive = true
        s.micPhase = DictationPhase.CONNECTING
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(0, s.micFrames, "starting: a still stop square")
        s.micPhase = DictationPhase.LISTENING
        s.setMicLevel(0.5f)
        looper.idleFor(Duration.ofMillis(400))
        val listening = s.micFrames
        assertTrue(listening in 3..16, "about 30 frames a second, not one per display frame: $listening")
        s.micPhase = DictationPhase.WORKING
        looper.idleFor(Duration.ofMillis(400))
        val working = s.micFrames
        assertTrue(working > listening, "the ring turns while working")
        s.micActive = false
        s.micPhase = DictationPhase.IDLE
        looper.idleFor(Duration.ofMillis(1000))
        assertTrue(s.micFrames <= working + 1, "no frame once the dictation is over")
        val over = s.micFrames
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(over, s.micFrames)
        s.micPhase = DictationPhase.ERROR
        looper.idleFor(Duration.ofMillis(500))
        assertEquals(over, s.micFrames, "a problem is not animated")
    }

    @Test
    fun withAnimationsRemovedOrTheLighterKeyboardTheStopButtonIsStill() {
        for (light in listOf(false, true)) {
            if (!light) durationScale(0f) else durationScale(1f)
            val s = strip()
            s.lightMode = light
            s.stopButton = true
            s.micActive = true
            s.micPhase = DictationPhase.LISTENING
            s.setMicLevel(1f)
            val first = picture(s)
            looper.idleFor(Duration.ofMillis(500))
            assertEquals(0, s.micFrames, "light=$light: no frame")
            assertTrue(same(first, picture(s)), "light=$light: a still stop button")
            val r = micBounds(s)
            assertEquals(KeyboardThemes.kaonDark().accentKeyText, first.getPixel(r.centerX(), r.centerY()), "light=$light: the stop square is there")
            s.micPhase = DictationPhase.WORKING
            val working = picture(s)
            looper.idleFor(Duration.ofMillis(500))
            assertEquals(0, s.micFrames)
            assertTrue(same(working, picture(s)), "light=$light: a still ring while working")
        }
    }

    @Test
    fun aHiddenStripDoesNotAnimate() {
        val s = strip()
        s.stopButton = true
        s.micActive = true
        s.micPhase = DictationPhase.LISTENING
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(s.micFrames > 0)
        s.visibility = View.INVISIBLE
        looper.idleFor(Duration.ofMillis(100))
        val hidden = s.micFrames
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(hidden, s.micFrames, "no frame while not shown")
        s.visibility = View.VISIBLE
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(s.micFrames > hidden, "it goes on when shown again")
        (s.parent as android.view.ViewGroup).removeView(s)
        looper.idleFor(Duration.ofMillis(100))
        val detached = s.micFrames
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(detached, s.micFrames, "nor once it left the window")
    }

    // ---- the mic key ----

    private val withMic = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false, voiceKey = true)

    private fun keyboard(theme: KeyboardTheme): KeyboardView {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = KeyboardView(activity)
        activity.setContentView(view)
        view.setLayout(withMic)
        view.setTheme(theme, animate = false)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun micKey(view: KeyboardView): Rect {
        val r = Rect()
        assertTrue(view.keyRect(withMic.keys.indexOfFirst { it.type == KeyType.MIC }, r))
        return r
    }

    @Test
    fun onTheMicKeyShowsAStopSquareWhileStartingAndRecordingAndOffItIs0132s() {
        durationScale(0f) // still pictures (the halo at rest)
        for ((name, theme) in themes) {
            val view = keyboard(theme)
            val r = micKey(view)
            for (phase in DictationPhase.entries) {
                view.micStopGlyph = false
                view.setDictation(phase, if (phase == DictationPhase.ERROR) DictationProblem.NO_SPEECH else null)
                val off = picture(view)
                view.micStopGlyph = true
                val on = picture(view)
                val changes = phase == DictationPhase.CONNECTING || phase == DictationPhase.LISTENING
                assertEquals(!changes, same(off, on), "$name $phase: only starting and recording look different")
                if (changes) {
                    assertEquals(theme.accentKeyText, on.getPixel(r.centerX(), r.centerY()), "$name $phase: the square's middle")
                    // a microphone's capsule has a gap under it; the square is solid there
                    val below = r.centerY() + (view.keyHeightPx() * 0.08f).toInt()
                    assertEquals(theme.accentKeyText, on.getPixel(r.centerX(), below), "$name $phase: solid")
                }
            }
            // a key that is never told about it draws as 0.1.32's (the switch is off until the service sets it)
            assertFalse(keyboard(theme).micStopGlyph, name)
        }
    }

    private companion object {
        const val ID_MIC = 23
    }
}
