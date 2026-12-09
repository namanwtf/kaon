package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.content.res.Configuration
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
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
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
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The emoji panel, the toolbar, the Undo chip and the emoji suggestions inside the real service: what the user would see
 * and tap, on a keyboard that is built again on fold and unfold.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EmojiServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private lateinit var ic: BaseInputConnection

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val panel get() = root.getChildAt(2) as EmojiPanelView

    private val oldExecutor = EmojiHooks.executorFactory
    private val oldProbe = EmojiHooks.probeFactory

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        EmojiHooks.executorFactory = { EmojiTestSupport.direct }
        EmojiHooks.probeFactory = { EmojiTestSupport.FakeProbe() }
        prefs = KaonPrefs.from(app)
        // these tests are about the toolbar, which is off by default since the suggestion bar has the mic and the emoji key
        // its own place: switch it on as a user would
        prefs.toolbarButton = true
        // these tests were written against the 0.1.13 toolbar (Emoji, then Settings, as virtual views 100 and 101): a user
        // who had switched the toolbar on before the toolbar got more buttons keeps exactly those two (KaonPrefs.migrate, run
        // when the keyboard starts), so they also check that the upgrade does (EditingServiceTest covers the new default)
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField()
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        EmojiHooks.executorFactory = oldExecutor
        EmojiHooks.probeFactory = oldProbe
    }

    private fun attachInputConnection() {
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
    }

    private fun startField(inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, fieldId: Int = 3, restarting: Boolean = false) {
        attachInputConnection()
        service.onStartInputView(EditorInfo().apply { this.inputType = inputType; this.fieldId = fieldId; packageName = "some.app" }, restarting)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun typeText(s: String) {
        for (ch in s) {
            if (ch == ' ') keyboard.listener!!.onSpace() else keyboard.listener!!.onText(ch.toString(), KeyDef.text(KeyType.TEXT, ch.toString()), false)
        }
        idle()
    }

    private fun text(): String = ic.getTextBeforeCursor(200, 0).toString() + "|" + ic.getTextAfterCursor(200, 0)

    private fun layoutAll(width: Int = 1080): Int {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return root.measuredHeight
    }

    private fun bounds(v: View, id: Int): Rect {
        val provider = ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!
        val r = Rect()
        provider.createAccessibilityNodeInfo(id)!!.getBoundsInParent(r)
        return r
    }

    private fun tap(v: View, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 30)) {
            val e = MotionEvent.obtain(t, at, action, x, y, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        idle()
    }

    private fun tapCentre(v: View, id: Int) = bounds(v, id).let { tap(v, it.exactCenterX(), it.exactCenterY()) }

    private fun openPanel() {
        layoutAll()
        if (bounds(strip, 100).width() == 0) { // suggestions are showing: the toggle opens the buttons over them
            tapCentre(strip, 20)
            layoutAll()
        }
        tapCentre(strip, 100) // the emoji button
        idle()
        layoutAll()
    }

    // ---- the strip is never blank ----

    @Test
    fun anEmptyTextFieldShowsTheToolbarInTheStrip() {
        layoutAll()
        assertEquals(View.VISIBLE, strip.visibility)
        assertTrue(bounds(strip, 100).width() > 0 && bounds(strip, 101).width() > 0)
        val bmp = Bitmap.createBitmap(strip.width, strip.height, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(bmp))
        var inked = 0
        val bg = bmp.getPixel(0, 0)
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) if (bmp.getPixel(x, y) != bg) inked++
        assertTrue(inked > 800, "the empty strip is blank")
    }

    @Test
    fun withTheToolbarSwitchedOffTheStripIsAsItWasBefore() {
        prefs.toolbarButton = false
        idle()
        layoutAll()
        assertEquals(0, bounds(strip, 100).width())
        // voice typing is offered from a fresh install now (built in), so the mic sits at the strip's end: drawn there, and
        // nothing anywhere else in the empty row, as in 0.1.5
        assertTrue(strip.micShown)
        val mic = bounds(strip, ID_MIC)
        assertTrue(inkedPixels(except = mic) == 0, "nothing is drawn in the empty row besides the mic: ${inkedPixels(except = mic)}")
        assertTrue(inkedPixels() > 0, "the mic is drawn")
        // with the mic on the bottom row instead (the 0.1.6 strip), the row is empty
        prefs.stripMic = false
        idle()
        layoutAll()
        assertFalse(strip.micShown)
        assertEquals(0, inkedPixels(), "nothing is drawn in the empty row, as in 0.1.5")
    }

    /** Pixels of the strip, drawn alone, that are not its background (outside [except], if given). */
    private fun inkedPixels(except: Rect? = null): Int {
        val bmp = Bitmap.createBitmap(strip.width, strip.height, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(bmp))
        val bg = bmp.getPixel(0, 0)
        var inked = 0
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
            if (except != null && except.contains(x, y)) continue
            if (bmp.getPixel(x, y) != bg) inked++
        }
        return inked
    }

    @Test
    fun theToolbarIsOffByDefaultAndEmojiSuggestionsOn() {
        // deliberate change: the toolbar was on by default up to 0.1.6; the emoji key and the strip's mic replace it
        assertFalse(KaonPrefs.Defaults.TOOLBAR_BUTTON)
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(KaonPrefs.from(app).toolbarButton)
        assertTrue(KaonPrefs.Defaults.SUGGEST_EMOJI)
    }

    @Test
    fun urlAndEmailFieldsKeepTheirHiddenStripAndPasswordFieldsHaveNoToolbar() {
        for (t in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        )) {
            startField(t, fieldId = t)
            assertEquals(View.INVISIBLE, strip.visibility)
            assertTrue(strip.toolbarItems.isEmpty(), "no toolbar for input type $t")
        }
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 77)
        assertTrue(strip.toolbarItems.isEmpty(), "no toolbar in a password field")
    }

    @Test
    fun theStripKeepsOneHeightFromFieldToField() {
        val plain = layoutAll()
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, fieldId = 40)
        assertEquals(plain, layoutAll())
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 41)
        assertEquals(plain, layoutAll())
        startField(InputType.TYPE_CLASS_NUMBER, fieldId = 42)
        assertEquals(plain, layoutAll())
    }

    @Test
    fun aFieldThatAsksForNoSuggestionsStillShowsTheToolbarInsteadOfAGap() {
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 7)
        layoutAll()
        assertEquals(View.VISIBLE, strip.visibility)
        assertTrue(bounds(strip, 100).width() > 0)
    }

    // ---- the panel ----

    @Test
    fun theEmojiButtonReplacesTheKeysWithThePanelAtTheSameHeight() {
        val before = layoutAll()
        val keysHeight = keyboard.measuredHeight
        openPanel()
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        assertEquals(before, root.measuredHeight, "the window does not change height")
        assertEquals(keysHeight, panel.measuredHeight)
    }

    @Test
    fun theWayBackBringsTheKeysBack() {
        openPanel()
        // the ABC key is at the bottom left of the panel
        tap(panel, 30f, panel.height - 20f)
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, keyboard.visibility)
    }

    @Test
    fun theEmojiButtonOnTheStripClosesThePanelToo() {
        openPanel()
        assertEquals(View.VISIBLE, panel.visibility)
        // the strip is still there above the panel
        layoutAll()
        tapCentre(strip, 100)
        assertEquals(View.GONE, panel.visibility)
    }

    @Test
    fun anEmojiTappedInThePanelIsInsertedAndRemembered() {
        typeText("hi ")
        openPanel()
        val density = app.resources.displayMetrics.density
        // the first cell of the first section: just below the tabs and the title
        tap(panel, 20f * density, (46f + 28f + 20f) * density)
        assertEquals("hi 😀|", text())
        assertEquals(listOf("😀"), EmojiStore.from(app).recents())
    }

    @Test
    fun theWordBeingTypedIsKeptAsTypedWhenAnEmojiIsInserted() {
        typeText("hel")
        openPanel()
        val density = app.resources.displayMetrics.density
        tap(panel, 20f * density, (46f + 28f + 20f) * density)
        assertEquals("hel😀|", text())
    }

    @Test
    fun backspaceInThePanelDeletesInTheField() {
        typeText("hi")
        openPanel()
        tap(panel, panel.width - 30f, panel.height - 20f)
        assertEquals("h|", text())
    }

    @Test
    fun nothingIsRememberedInAFieldThatMustNotBeLearnedFrom() {
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 8)
        openPanel()
        val density = app.resources.displayMetrics.density
        tap(panel, 20f * density, (46f + 28f + 20f) * density)
        assertEquals("😀|", text(), "it is inserted")
        assertEquals(emptyList(), EmojiStore.from(app).recents())
    }

    @Test
    fun aNewFieldClosesThePanel() {
        openPanel()
        startField(fieldId = 99)
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, keyboard.visibility)
    }

    @Test
    fun foldingOrUnfoldingKeepsThePanelOpenOnTheNewView() {
        openPanel()
        panel.scrollOffset = 400f
        val scrolled = panel.scrollOffset
        assertTrue(scrolled > 0f)
        val old = root
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        assertNotSame(old, root)
        startField(restarting = false) // the system says new, it is the same field
        layoutAll(1700)
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        assertEquals(scrolled, panel.scrollOffset, "the scroll position is carried over")
        // and the strip above it still has its toolbar
        assertTrue(bounds(strip, 100).width() > 0)
    }

    @Test
    fun foldingKeepsTheToolbarOpenOverSuggestions() {
        typeText("he")
        layoutAll()
        tapCentre(strip, 20) // the toggle
        layoutAll()
        assertTrue(strip.toolbarOpen)
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField(restarting = false)
        assertTrue(strip.toolbarOpen)
    }

    @Test
    fun theViewIsRebuiltWithTheSameChildOrder() {
        // other code addresses the strip and the keys by position
        assertTrue(root.getChildAt(0) is SuggestionStripView)
        assertTrue(root.getChildAt(1) is KeyboardView)
        assertTrue(root.getChildAt(2) is EmojiPanelView)
        // 0.1.17: the editing keys come after them, so the first three keep their places
        assertTrue(root.getChildAt(3) is io.github.namanwtf.kaon.keyboard.EditingPanelView)
        assertEquals(4, root.childCount)
    }

    @Test
    fun searchRoutesTheLettersToTheQueryAndShowsResultsInTheStrip() {
        openPanel()
        tap(panel, panel.width / 2f, panel.height - 20f) // the search pill
        layoutAll()
        assertEquals(View.VISIBLE, keyboard.visibility, "the letters are the search keyboard")
        assertNotNull(strip.search)
        typeText("pizza")
        assertEquals("pizza", strip.search!!.query)
        assertEquals("🍕", strip.search!!.results.first())
        assertEquals("|", text(), "nothing went into the field")
        layoutAll()
        tapCentre(strip, 1000)
        assertEquals("🍕|", text())
        assertTrue(keyboard.visibility == View.VISIBLE)
    }

    @Test
    fun theSearchHasAWayBackToThePanel() {
        openPanel()
        tap(panel, panel.width / 2f, panel.height - 20f)
        layoutAll()
        tapCentre(strip, 22)
        assertNull(strip.search)
        assertEquals(View.VISIBLE, panel.visibility)
    }

    @Test
    fun settingsOpenFromTheToolbar() {
        layoutAll()
        tapCentre(strip, 101)
        // a launcher intent exists in the test app or not; either way the keyboard stays usable and the toolbar closes
        assertEquals(View.VISIBLE, keyboard.visibility)
    }

    // ---- the Undo chip ----

    @Test
    fun aDeletedWordShowsAnUndoChipThatPutsItBack() {
        typeText("alpha beta ")
        keyboard.gestureHost.onDeleteWord()
        assertEquals("alpha |", text())
        assertNull(strip.undoLabel, "not at once: fast typing never flashes it")
        idleFor(400)
        assertEquals(app.getString(R.string.undo_chip), strip.undoLabel)
        layoutAll()
        tapCentre(strip, 21)
        assertEquals("alpha beta |", text())
        assertNull(strip.undoLabel)
    }

    @Test
    fun theChipGoesAfterAboutThreeSeconds() {
        typeText("alpha beta ")
        keyboard.gestureHost.onDeleteWord()
        idleFor(400)
        assertNotNull(strip.undoLabel)
        idleFor(3200)
        assertNull(strip.undoLabel)
    }

    @Test
    fun typingOrMovingTheCursorRemovesTheChip() {
        typeText("alpha beta ")
        keyboard.gestureHost.onDeleteWord()
        idleFor(400)
        assertNotNull(strip.undoLabel)
        typeText("x")
        assertNull(strip.undoLabel)
    }

    @Test
    fun noChipWithoutAnythingToUndo() {
        typeText("alpha beta ")
        idleFor(1000)
        assertNull(strip.undoLabel)
    }

    @Test
    fun noChipInAFieldThatMustNotBeLearnedFrom() {
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 11)
        typeText("alpha beta ")
        keyboard.gestureHost.onDeleteWord()
        idleFor(500)
        assertNull(strip.undoLabel)
    }

    @Test
    fun aFoldDoesNotLeaveAStaleChipOnTheNewView() {
        typeText("alpha beta ")
        keyboard.gestureHost.onDeleteWord()
        idleFor(400)
        assertNotNull(strip.undoLabel)
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        startField(restarting = false)
        // the field is started afresh, so there is nothing left to undo: no chip, and typing still works
        assertNull(strip.undoLabel)
        typeText("ok")
        assertEquals("ok|", text())
    }

    // ---- emoji suggestions ----

    private fun emojiChipTap() {
        layoutAll()
        tapCentre(strip, 30)
    }

    @Test
    fun aWordThatNamesAnEmojiShowsAChipAndTappingItInsertsTheEmojiAfterTheWord() {
        typeText("pizza")
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0, "an emoji chip is shown")
        emojiChipTap()
        assertEquals("pizza 🍕 |", text())
        assertEquals(listOf("🍕"), EmojiStore.from(app).recents())
        layoutAll()
        assertEquals(0, bounds(strip, 30).width(), "it is gone after it was taken")
    }

    @Test
    fun theSuggestionIsFoundForCapitalsAndAnApostrophe() {
        typeText("Pizza's")
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0)
    }

    @Test
    fun aSuggestedEmojiCountsInTheRecentsOfThePanel() {
        typeText("pizza")
        emojiChipTap()
        openPanel()
        val density = app.resources.displayMetrics.density
        tap(panel, 20f * density, (46f + 28f + 20f) * density)
        // the recents are the first section, and the first recent is the pizza
        assertTrue(text().endsWith("🍕 🍕|") || text().contains("🍕 🍕"), text())
    }

    @Test
    fun noChipWhileTheSettingIsOff() {
        prefs.suggestEmoji = false
        idle()
        typeText("pizza")
        layoutAll()
        assertEquals(0, bounds(strip, 30).width())
    }

    @Test
    fun noChipWhenSuggestionsAreOff() {
        prefs.suggestions = false
        idle()
        typeText("pizza")
        layoutAll()
        assertEquals(0, bounds(strip, 30).width())
    }

    @Test
    fun noChipInPasswordIncognitoNoSuggestionUrlAndEmailFields() {
        val types = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        )
        for ((i, t) in types.withIndex()) {
            startField(t, fieldId = 200 + i)
            typeText("pizza")
            layoutAll()
            assertEquals(0, bounds(strip, 30).width(), "a chip in input type $t")
        }
        prefs.incognitoForce = true
        idle()
        startField(fieldId = 300)
        typeText("pizza")
        layoutAll()
        assertEquals(0, bounds(strip, 30).width(), "a chip in an incognito field")
    }

    @Test
    fun theChipUsesTheRememberedSkinTone() {
        EmojiStore.from(app).setTone("👋", 4)
        typeText("hello")
        layoutAll()
        emojiChipTap()
        assertEquals("hello 👋🏿 |", text())
    }

    @Test
    fun aGlyphTheFontCannotDrawIsNotSuggested() {
        EmojiHooks.probeFactory = { EmojiTestSupport.FakeProbe { it == "🍕" } }
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField()
        typeText("pizza")
        layoutAll()
        assertEquals(0, bounds(strip, 30).width())
    }

    @Test
    fun withFewerEmojiSuggestionsThereAreNoTwoInARowAsIn016() {
        // changed on purpose: 0.1.6's rarity is now the "Fewer emoji suggestions" setting (off by default)
        prefs.fewerEmoji = true
        idle()
        typeText("pizza ")
        typeText("love")
        layoutAll()
        assertEquals(0, bounds(strip, 30).width(), "the word right after one that had a suggestion gets none")
        typeText(" is pizza")
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0, "a few words later it is allowed again")
    }

    @Test
    fun byDefaultTheNextWordMayHaveItsOwnEmojiAndAPhraseBeatsItsWords() {
        typeText("pizza ")
        typeText("love")
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0, "the word right after one that had a suggestion gets its own")
        typeText(" you")
        layoutAll()
        emojiChipTap()
        assertEquals("pizza love you ❤️ |", text(), "the phrase's emoji")
        typeText("Happy birthday")
        layoutAll()
        emojiChipTap()
        assertTrue(text().endsWith("Happy birthday 🎂 |"), text())
        typeText("Happy birthd")
        layoutAll()
        emojiChipTap()
        assertTrue(text().endsWith("Happy birthday 🎂 Happy birthday 🎂 |"), "tapping the emoji of a beginning finishes the word: ${text()}")
    }

    @Test
    fun tappingTheEmojiNeverTurnsATypedWordIntoALongerOne() {
        var field = 100
        for ((typed, wrong) in listOf(
            "have a good week" to "weekend", "happy holiday" to "holidays", "safe travel" to "travels", "sweet dream" to "dreams",
            "just land" to "landed", "so hung" to "🍽", "happy thank" to "🦃", "good after" to "☀", "merry christ" to "🎄",
        )) {
            startField(fieldId = ++field)
            typeText(typed)
            layoutAll()
            if (bounds(strip, 30).width() > 0) emojiChipTap()
            val t = text()
            assertTrue(t.startsWith(typed) && t.getOrNull(typed.length).let { it == ' ' || it == '|' }, "the word stays as typed: $t")
            assertFalse(wrong in t, "\"$typed\" became $t")
        }
        // the same tap where the data allows the beginning finishes it
        startField(fieldId = ++field)
        typeText("merry christm")
        emojiChipTap()
        assertEquals("merry christmas 🎄 |", text())
    }

    /** The emoji chips on the bar now, by the names TalkBack reads ("birthday cake"), first to last. */
    private fun chips(): List<String> {
        layoutAll()
        val provider = ViewCompat.getAccessibilityDelegate(strip)!!.getAccessibilityNodeProvider(strip)!!
        return (30..31).filter { runCatching { bounds(strip, it).width() > 0 }.getOrDefault(false) }.map { id ->
            val n = provider.createAccessibilityNodeInfo(id)!!
            (n.contentDescription ?: n.text).toString().substringAfter(": ")
        }
    }

    /** A fold or unfold: the system rebuilds the keyboard window and starts the same field again (the text stays). */
    private fun foldInTheSameField() {
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic) // the same field, the same text
                }
            }
            c = c.superclass
        }
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; fieldId = 3; packageName = "some.app" }, false)
        idle()
    }

    @Test
    fun aFoldKeepsTheEmojiOnOffer() {
        typeText("Happy birthday ")
        assertEquals(listOf("birthday cake", "party popper"), chips())
        foldInTheSameField()
        assertEquals("Happy birthday |", text())
        assertEquals(listOf("birthday cake", "party popper"), chips(), "the new bar shows the same offer")
    }

    @Test
    fun aFoldInATopicSentenceKeepsTheTopic() {
        typeText("So tired after ")
        foldInTheSameField()
        typeText("work")
        assertEquals(listOf("sleeping face", "briefcase"), chips())
    }

    @Test
    fun inATopicSentenceTheWordsOwnEmojiFinishesTheWordAndTheTopicsDoesNot() {
        typeText("so tired after the birthd")
        assertEquals(listOf("sleeping face", "birthday cake"), chips())
        layoutAll()
        tapCentre(strip, 31)
        assertEquals("so tired after the birthday 🎂 |", text())
        startField(fieldId = 78)
        typeText("so tired after the birthd")
        layoutAll()
        tapCentre(strip, 30)
        assertEquals("so tired after the birthd 😴 |", text())
    }

    @Test
    fun aTopicKeepsItsEmojiToTheEndOfTheSentence() {
        typeText("so tired after the long ")
        typeText("shift")
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0, "the sleepy face is still offered at the end of the sentence")
        emojiChipTap()
        assertEquals("so tired after the long shift 😴 |", text())
    }

    @Test
    fun switchingFewerEmojiSuggestionsOnBringsBack016() {
        prefs.fewerEmoji = true
        idle()
        typeText("happy") // (the first letter starts reading the emoji data)
        layoutAll()
        assertTrue(bounds(strip, 30).width() > 0, "the smile for happy")
        typeText(" birthd")
        layoutAll()
        // 0.1.6 had no phrases and never two words in a row: "happy" had the smile, so "birthd" gets nothing
        assertEquals(0, bounds(strip, 30).width())
        prefs.fewerEmoji = false
        idle()
        startField(fieldId = 77)
        typeText("good night")
        layoutAll()
        emojiChipTap()
        assertEquals("good night 😴 |", text())
    }

    @Test
    fun aSuggestionIsNotLearnedAsAWord() {
        typeText("pizza")
        emojiChipTap()
        assertFalse(text().contains("pizza🍕"))
    }

    @Test
    fun theDataIsNotReadUntilAWordIsTyped() {
        // a keyboard that is only opened and left alone never loads the emoji data
        val probe = EmojiTestSupport.FakeProbe()
        EmojiHooks.probeFactory = { probe }
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField(fieldId = 500)
        idle()
        assertEquals(0, probe.calls)
        typeText("p")
        assertTrue(probe.calls > 0, "the first word starts the read")
    }

    // ---- the toolbar on other pages and in other states ----

    @Test
    fun theSymbolsPageKeepsItsStripAsItWasAndTheLettersGetTheToolbarBack() {
        layoutAll()
        assertTrue(strip.toolbarItems.isNotEmpty())
        keyboard.listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        idle()
        assertTrue(strip.toolbarItems.isEmpty(), "no toolbar on the symbols page")
        layoutAll()
        // the mic (voice typing is offered from a fresh install) keeps its place at the end; the rest is as empty as it always was
        val mic = if (strip.micShown) bounds(strip, ID_MIC) else null
        assertEquals(0, inkedPixels(except = mic), "the strip is as empty there as it always was")
        prefs.stripMic = false
        idle()
        layoutAll()
        assertEquals(0, inkedPixels(), "with the mic on the bottom row, the strip is as empty there as it always was")
        prefs.stripMic = true
        idle()
        keyboard.listener!!.onLayerSwitch(LayerKind.LETTERS)
        idle()
        assertTrue(strip.toolbarItems.isNotEmpty())
        assertEquals(View.VISIBLE, strip.visibility)
    }

    @Test
    fun theFirstLetterTypedClosesTheOpenToolbarSoSuggestionsAreNotHidden() {
        typeText("he")
        layoutAll()
        tapCentre(strip, 20)
        assertTrue(strip.toolbarOpen)
        typeText("l")
        assertFalse(strip.toolbarOpen)
        layoutAll()
        assertEquals(0, bounds(strip, 100).width(), "the suggestions are showing again")
    }

    @Test
    fun withTheToolbarOffThePanelCannotBeOpenedButEmojiSuggestionsStillWork() {
        prefs.toolbarButton = false
        idle()
        typeText("pizza")
        layoutAll()
        assertEquals(0, bounds(strip, 100).width(), "no toolbar buttons")
        assertEquals(0, bounds(strip, 20).width().coerceAtMost(0))
        assertTrue(bounds(strip, 30).width() > 0, "the emoji chip is there")
        emojiChipTap()
        assertEquals("pizza 🍕 |", text())
    }

    @Test
    fun theStripIsMirroredForARightToLeftLayout() {
        prefs.currentLayout = "ar_standard"
        idle()
        layoutAll()
        assertTrue(strip.rtl)
        val w = strip.width
        assertTrue(bounds(strip, 100).centerX() > bounds(strip, 101).centerX(), "the first button is at the right")
        assertTrue(bounds(strip, 100).right > w - 24)
        prefs.currentLayout = "en_qwerty"
        idle()
        assertFalse(strip.rtl)
    }

    // ---- memory ----

    private fun emojiDataLoaded(): Boolean {
        val f = KaonInputMethodService::class.java.getDeclaredField("emoji")
        f.isAccessible = true
        val controller = f.get(service) as io.github.namanwtf.kaon.keyboard.emoji.EmojiController
        return controller.data != null
    }

    @Test
    fun theEmojiDataIsFreedAfterTheGracePeriodOnceTheKeyboardHides() {
        typeText("pizza")
        assertTrue(emojiDataLoaded(), "typing with suggestions read the data")
        service.onWindowHidden()
        idleFor(KaonInputMethodService.EMOJI_GRACE_MS - 1000)
        assertTrue(emojiDataLoaded(), "still there during the grace period")
        idleFor(2000)
        assertFalse(emojiDataLoaded(), "freed after it")
    }

    @Test
    fun showingTheKeyboardAgainInTheGracePeriodKeepsTheData() {
        typeText("pizza")
        service.onWindowHidden()
        idleFor(10_000)
        startField(restarting = true)
        idleFor(KaonInputMethodService.EMOJI_GRACE_MS)
        assertTrue(emojiDataLoaded())
    }

    @Test
    fun anOpenPanelReadsTheDataAgainAfterItWasFreed() {
        openPanel()
        assertTrue(emojiDataLoaded())
        service.onWindowHidden()
        idleFor(KaonInputMethodService.EMOJI_GRACE_MS + 1000)
        assertFalse(emojiDataLoaded())
        startField(restarting = true)
        layoutAll()
        assertTrue(emojiDataLoaded(), "the panel that was open asks for its data again")
        assertTrue(panel.visibility == View.VISIBLE)
    }

    private companion object {
        /** The strip's mic, as its accessibility helper numbers it. */
        const val ID_MIC = 23
    }
}
