package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.dictation.DictationPhase
import io.github.namanwtf.kaon.dictation.DictationProblem
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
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
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Where the microphone key sits, that it can be tapped, and what the keyboard and the strip look like while dictating. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class VoiceKeyTest {
    private val repo = SwipeTestSupport.repo
    private val withMic = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false, voiceKey = true)
    private val without = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)

    private fun bottom(l: KeyboardLayout) = l.rows[l.bottomRowIndex()]

    // ---- layout ----

    @Test
    fun theMicKeySitsRightAfterTheGlobeAndTakesItsWidthFromTheSpaceBar() {
        val keys = bottom(withMic).keys
        val globe = keys.indexOfFirst { it.type == KeyType.LANGUAGE_SWITCH }
        assertEquals(KeyType.MIC, keys[globe + 1].type)
        assertEquals(bottom(without).totalWeight, bottom(withMic).totalWeight, 0.001f, "the other keys keep their width")
        val space = keys.first { it.type == KeyType.SPACE }.weight
        assertEquals(bottom(without).keys.first { it.type == KeyType.SPACE }.weight - 1f, space, 0.001f)
        assertEquals(1, withMic.keys.count { it.type == KeyType.MIC })
        assertEquals(without.rows.size, withMic.rows.size)
    }

    @Test
    fun theMicKeyIsOffByDefaultAndOnlyOnPlainTextPages() {
        assertTrue(without.keys.none { it.type == KeyType.MIC })
        for (v in listOf(FieldVariant.EMAIL, FieldVariant.URL, FieldVariant.PASSWORD)) {
            val l = repo.resolve("en_qwerty", LayerKind.LETTERS, v, false, voiceKey = true)
            assertTrue(l.keys.none { it.type == KeyType.MIC }, "$v")
        }
        for (layer in listOf(LayerKind.SYMBOLS1, LayerKind.SYMBOLS2, LayerKind.NUMERIC, LayerKind.PHONE)) {
            val l = repo.resolve("en_qwerty", layer, FieldVariant.TEXT, false, voiceKey = true)
            assertTrue(l.keys.none { it.type == KeyType.MIC }, "$layer")
        }
    }

    @Test
    fun everyShippedLanguageGetsExactlyOneMicKeyAndKeepsItsRowWidth() {
        for (id in repo.languageIds) {
            val plain = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false)
            val mic = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, true, voiceKey = true)
            assertEquals(1, mic.keys.count { it.type == KeyType.MIC }, id)
            assertEquals(bottom(plain).totalWeight, bottom(mic).totalWeight, 0.001f, id)
            // on a flick pad every key is a fifth of the row (wider than 1.5 keys of ten), so one key is enough
            assertTrue(bottom(mic).keys.first { it.type == KeyType.SPACE }.weight >= if (plain.flick) 1f else 1.5f, "$id space bar stays usable")
            assertEquals(plain.letters, mic.letters, "$id swipe letters unchanged")
        }
    }

    @Test
    fun theTransformIsIdempotentAndResultsAreCached() {
        assertSame(withMic, LayoutTransforms.withVoiceKey(withMic, FieldVariant.TEXT))
        assertSame(withMic, repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false, voiceKey = true))
        assertNotSame(without, withMic)
    }

    @Test
    fun theSessionOffersTheKeyOnlyWhereItBelongs() {
        val s = KeyboardSession(repo)
        assertTrue(s.current().keys.none { it.type == KeyType.MIC })
        s.voiceKey = true
        s.startField(LayerKind.LETTERS, FieldVariant.TEXT)
        assertTrue(s.current().keys.any { it.type == KeyType.MIC })
        s.startField(LayerKind.LETTERS, FieldVariant.PASSWORD)
        assertTrue(s.current().keys.none { it.type == KeyType.MIC })
        s.startField(LayerKind.NUMERIC, FieldVariant.TEXT)
        assertTrue(s.current().keys.none { it.type == KeyType.MIC })
        s.startField(LayerKind.LETTERS, FieldVariant.TEXT)
        s.switchLayer(LayerKind.SYMBOLS1)
        assertTrue(s.current().keys.none { it.type == KeyType.MIC })
        s.voiceKey = false
        s.switchLayer(LayerKind.LETTERS)
        assertTrue(s.current().keys.none { it.type == KeyType.MIC })
    }

    // ---- the key on screen ----

    private class Recorder : KeyboardListener {
        var mics = 0
        var texts = 0
        override fun onText(text: String, key: KeyDef, fromPopup: Boolean) { texts++ }
        override fun onDelete(repeatCount: Int) {}
        override fun onSpace() {}
        override fun onEnter() {}
        override fun onLayerSwitch(target: LayerKind) {}
        override fun onLanguageSwitch() {}
        override fun onLanguagePicker() {}
        override fun onShiftChanged(state: ShiftState) {}
        override fun onOneHandedExit() {}
        override fun onMic() { mics++ }
    }

    private fun attached(): KeyboardView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = KeyboardView(activity)
        activity.setContentView(view)
        view.setLayout(withMic)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun tap(view: View, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        for ((a, time) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 40)) {
            val e = MotionEvent.obtain(t, time, a, x, y, 0)
            view.dispatchTouchEvent(e)
            e.recycle()
        }
    }

    private fun micCentre(view: KeyboardView): Pair<Float, Float> {
        val i = withMic.keys.indexOfFirst { it.type == KeyType.MIC }
        val r = Rect()
        assertTrue(view.keyRect(i, r))
        return r.exactCenterX() to r.exactCenterY()
    }

    @Test
    fun tappingTheMicKeyReportsItAndTypesNothing() {
        val view = attached()
        val rec = Recorder()
        view.listener = rec
        val (x, y) = micCentre(view)
        tap(view, x, y)
        assertEquals(1, rec.mics)
        assertEquals(0, rec.texts)
    }

    @Test
    fun theMicKeyHasADescriptionThatFollowsTheState() {
        val view = attached()
        val helper = view.accessibilityDelegate
        assertNotNull(helper)
        fun describe(): String {
            val i = withMic.keys.indexOfFirst { it.type == KeyType.MIC }
            val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(view)!!.getAccessibilityNodeProvider(view)!!
            return provider.createAccessibilityNodeInfo(i)!!.contentDescription.toString()
        }
        assertEquals("Dictate", describe())
        view.setDictation(DictationPhase.LISTENING, null)
        assertEquals("Stop dictating", describe())
        view.setDictation(DictationPhase.WORKING, null)
        assertEquals("Cancel dictation", describe())
        view.setDictation(DictationPhase.ERROR, DictationProblem.NO_SPEECH)
        assertEquals("Dictate", describe())
    }

    @Test
    fun everyPhaseDrawsInBothThemesWithoutTrouble() {
        val view = attached()
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        for (theme in listOf(KeyboardThemes.kaonDark(), KeyboardThemes.kaonLight())) {
            view.setTheme(theme, animate = false)
            for (phase in DictationPhase.entries) {
                for (problem in listOf(null, DictationProblem.ADDON_MISSING, DictationProblem.NO_SPEECH)) {
                    view.setDictation(phase, problem)
                    view.setDictationLevel(0.8f)
                    view.draw(Canvas(bmp))
                }
            }
        }
        view.setDictation(DictationPhase.IDLE, null)
    }

    @Test
    fun theMicKeyChangesLookWhileListening() {
        val view = attached()
        val (x, y) = micCentre(view)
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.setTheme(KeyboardThemes.kaonDark(), animate = false)
        view.draw(Canvas(bmp))
        // beside the icon, still on the key: the key fill
        val cornerX = (x - 40).toInt()
        val cornerY = y.toInt()
        val idle = bmp.getPixel(cornerX, cornerY)
        view.setDictation(DictationPhase.LISTENING, null)
        view.draw(Canvas(bmp))
        assertEquals(KeyboardThemes.BLUE, bmp.getPixel(cornerX, cornerY), "the key turns Kaon blue")
        assertTrue(idle != KeyboardThemes.BLUE)
    }

    @Test
    fun nothingKeepsAnimatingOnceTheDictationIsOver() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        assertEquals(0, view.micFrames)
        view.setDictation(DictationPhase.LISTENING, null)
        view.setDictationLevel(0.5f)
        looper.idleFor(Duration.ofMillis(400))
        val whileListening = view.micFrames
        assertTrue(whileListening in 3..16, "about 30 frames a second while listening, not one per display frame: $whileListening")
        view.setDictation(DictationPhase.IDLE, null)
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(whileListening, view.micFrames, "no frame once the dictation is over")
        view.setDictation(DictationPhase.WORKING, null)
        looper.idleFor(Duration.ofMillis(400))
        assertTrue(view.micFrames > whileListening, "the spinner turns while working")
        view.setDictation(DictationPhase.ERROR, DictationProblem.FAILED)
        val atError = view.micFrames
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(atError, view.micFrames, "a problem is shown still")
    }

    @Test
    fun withTheStopButtonOffTheHaloKeepsTheFramesOf0132ThroughSilence() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        assertFalse(view.micStopGlyph)
        view.setDictation(DictationPhase.LISTENING, null)
        view.setDictationLevel(0.6f)
        looper.idleFor(Duration.ofMillis(3300))
        val quiet = view.micFrames
        looper.idleFor(Duration.ofMillis(1000))
        assertTrue(view.micFrames - quiet in 20..40, "about 30 frames a second all along, as in 0.1.32: ${view.micFrames - quiet}")
    }

    @Test
    fun throughSilenceTheHaloRestsAndNoFrameIsDrawn() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        view.micStopGlyph = true // "Show a stop button while dictating"
        view.setDictation(DictationPhase.LISTENING, null)
        view.setDictationLevel(0.6f)
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(view.micFrames > 0)
        looper.idleFor(Duration.ofMillis(3000)) // no new report: the level fades to silence
        val rest = view.micFrames
        looper.idleFor(Duration.ofMillis(2000))
        assertEquals(rest, view.micFrames, "at rest: no frame (with the stop button; the halo looks the same)")
        repeat(20) { view.setDictationLevel(0.002f) }
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals(rest, view.micFrames, "silence reported does not wake it")
        view.setDictationLevel(0.7f)
        looper.idleFor(Duration.ofMillis(200))
        assertTrue(view.micFrames > rest, "the voice starts it again")
    }

    @Test
    fun theLighterKeyboardDrawsAStillMicrophoneWhileWorking() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        val (x, y) = micCentre(view)
        view.setTheme(KeyboardThemes.kaonDark(), animate = false)
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        fun picture(): IntArray {
            bmp.eraseColor(0)
            view.draw(Canvas(bmp))
            val h = (view.keyHeightPx() / 2f).toInt().coerceAtLeast(4)
            return IntArray(4 * h * h).also { bmp.getPixels(it, 0, 2 * h, (x - h).toInt(), (y - h).toInt(), 2 * h, 2 * h) }
        }
        view.setDictation(DictationPhase.WORKING, null)
        val spinner = picture()
        view.lightMode = true
        view.invalidate()
        looper.idleFor(Duration.ofMillis(20)) // one frame: on the lighter keyboard every fade ends in it
        val still = picture()
        assertTrue(!spinner.contentEquals(still), "a microphone, not a stopped spinner")
        val frames = view.micFrames
        looper.idleFor(Duration.ofMillis(500))
        assertEquals(frames, view.micFrames, "no frame on the lighter keyboard")
        assertTrue(still.contentEquals(picture()), "and it stays still")
        view.setDictation(DictationPhase.IDLE, null)
    }

    @Test
    fun aHiddenKeyboardDoesNotAnimateTheMicAndPicksUpWhenShownAgain() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        view.setDictation(DictationPhase.LISTENING, null)
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(view.micFrames > 0)

        view.visibility = View.INVISIBLE
        looper.idleFor(Duration.ofMillis(100)) // an already scheduled frame may still run and must draw nothing
        val hidden = view.micFrames
        looper.idleFor(Duration.ofMillis(1500))
        assertEquals(hidden, view.micFrames, "no frame while the view is not shown")

        view.visibility = View.VISIBLE
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(view.micFrames > hidden, "and it goes on once the view is shown again")
    }

    @Test
    fun aKeyboardWhoseWindowIsHiddenOrDetachedDoesNotAnimateTheMic() {
        val view = attached()
        val looper = shadowOf(Looper.getMainLooper())
        view.setDictation(DictationPhase.WORKING, null)
        looper.idleFor(Duration.ofMillis(300))
        assertTrue(view.micFrames > 0)

        view.dispatchWindowVisibilityChanged(View.GONE)
        looper.idleFor(Duration.ofMillis(100))
        val hidden = view.micFrames
        looper.idleFor(Duration.ofMillis(1500))
        assertEquals(hidden, view.micFrames, "no frame while the window is hidden")

        view.dispatchWindowVisibilityChanged(View.VISIBLE)
        looper.idleFor(Duration.ofMillis(300))
        val shown = view.micFrames
        assertTrue(shown > hidden, "it goes on when the window is shown again")

        (view.parent as ViewGroup).removeView(view)
        looper.idleFor(Duration.ofMillis(100))
        val detached = view.micFrames
        looper.idleFor(Duration.ofMillis(1500))
        assertEquals(detached, view.micFrames, "no frame once the view left the window")
    }

    // ---- the strip ----

    private fun strip(): SuggestionStripView {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SuggestionStripView(activity)
        activity.setContentView(s)
        s.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, 1080, s.measuredHeight)
        return s
    }

    @Test
    fun theStripShowsTheStatusInsteadOfSuggestionsAndTheActionPillIsTheOnlyTarget() {
        val s = strip()
        var picked = -1
        var actions = 0
        s.onCandidateClick = { picked = it }
        s.onVoiceAction = { actions++ }
        s.setCandidates(listOf(Candidate("hello", CandidateKind.TYPED), Candidate("help", CandidateKind.COMPLETION)))
        s.setVoiceStatus(VoiceStripStatus("Voice typing needs the add-on.", transcript = false, actionLabel = "Get add-on"))
        val bmp = Bitmap.createBitmap(1080, s.height, Bitmap.Config.ARGB_8888)
        s.draw(Canvas(bmp))

        tap(s, 100f, s.height / 2f) // where the first suggestion would be
        assertEquals(-1, picked, "suggestions are not tappable while the status is shown")
        assertEquals(0, actions)
        tap(s, 1050f, s.height / 2f) // the pill sits at the right edge
        assertEquals(1, actions)
    }

    @Test
    fun aStatusWithoutAnActionHasNoPill() {
        val s = strip()
        var actions = 0
        s.onVoiceAction = { actions++ }
        s.setVoiceStatus(VoiceStripStatus("Listening\u2026", transcript = false))
        tap(s, 1050f, s.height / 2f)
        assertEquals(0, actions)
    }

    @Test
    fun leavingVoiceModeBringsTheSuggestionsBack() {
        val s = strip()
        var picked = -1
        s.onCandidateClick = { picked = it }
        s.setCandidates(listOf(Candidate("hello", CandidateKind.TYPED), Candidate("help", CandidateKind.COMPLETION)))
        s.setVoiceStatus(VoiceStripStatus("Listening\u2026", transcript = false))
        s.setVoiceStatus(null)
        assertEquals(null, s.voice)
        tap(s, 100f, s.height / 2f)
        assertEquals(0, picked)
    }

    @Test
    fun aLongTranscriptKeepsItsEndAndEverythingDraws() {
        val s = strip()
        s.setVoiceStatus(VoiceStripStatus("word ".repeat(80) + "LAST", transcript = true))
        s.draw(Canvas(Bitmap.createBitmap(1080, s.height, Bitmap.Config.ARGB_8888)))
        s.setVoiceStatus(VoiceStripStatus("x", transcript = false, actionLabel = "Open"))
        s.draw(Canvas(Bitmap.createBitmap(1080, s.height, Bitmap.Config.ARGB_8888)))
    }
}
