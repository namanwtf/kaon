package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.EditingPanelView
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.ToolbarChoice
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The toolbar's new buttons and the editing keys inside the real service: what the user sees and taps, on the cover screen
 * (411 dp) and the unfolded screen (724 dp, split), one-handed, and when the window is built again on a fold. With
 * KAON_SCREENSHOTS set, pictures of the toolbar and the keys in the light and dark themes are written there for review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EditingServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var prefs: KaonPrefs
    private lateinit var ic: BaseInputConnection

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val emojiPanel get() = root.getChildAt(2) as EmojiPanelView
    private val editPanel get() = root.getChildAt(3) as EditingPanelView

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
        // a new install: the keyboard starts (and brings the settings up to date) before the user switches the toolbar on
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        prefs.toolbarButton = true // off by default (0.1.7); the user switches it on
        prefs.themeMode = ThemeMode.DARK
        prefs.dynamicColor = false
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

    private fun startField(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 3, restarting: Boolean = false, newConnection: Boolean = true) {
        if (newConnection) attachInputConnection()
        val e = ic.editable!!
        lastStart = Selection.getSelectionStart(e)
        lastEnd = Selection.getSelectionEnd(e)
        service.onStartInputView(
            EditorInfo().apply {
                this.inputType = inputType
                this.fieldId = fieldId
                packageName = "some.app"
                initialSelStart = Selection.getSelectionStart(e)
                initialSelEnd = Selection.getSelectionEnd(e)
            },
            restarting,
        )
        idle()
    }

    private var lastStart = 0
    private var lastEnd = 0

    /** The field tells the keyboard where its selection is now (a real app does after every change). */
    private fun sync() {
        val e = ic.editable!!
        val s = Selection.getSelectionStart(e)
        val en = Selection.getSelectionEnd(e)
        service.onUpdateSelection(lastStart, lastEnd, s, en, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e))
        lastStart = s
        lastEnd = en
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    }

    private fun typeText(s: String) {
        for (ch in s) {
            if (ch == ' ') keyboard.listener!!.onSpace() else keyboard.listener!!.onText(ch.toString(), KeyDef.text(KeyType.TEXT, ch.toString()), false)
            sync()
        }
        idle()
    }

    private fun text(): String = ic.getTextBeforeCursor(200, 0).toString() + "|" + ic.getTextAfterCursor(200, 0)

    private fun widthPx() = app.resources.displayMetrics.widthPixels

    private fun layoutAll(width: Int = widthPx()): Int {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return root.measuredHeight
    }

    private fun provider(v: View) = ViewCompat.getAccessibilityDelegate(v)!!.getAccessibilityNodeProvider(v)!!

    private fun bounds(v: View, id: Int): Rect = Rect().also { provider(v).createAccessibilityNodeInfo(id)!!.getBoundsInParent(it) }

    private fun tap(v: View, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 30)) {
            val e = MotionEvent.obtain(t, at, action, x, y, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        idle()
    }

    /** Taps toolbar button number [index] (opening the toolbar over suggestions first when they show). */
    private fun tapToolbar(index: Int) {
        layoutAll()
        if (bounds(strip, 100 + index).width() == 0) {
            bounds(strip, 20).let { tap(strip, it.exactCenterX(), it.exactCenterY()) }
            layoutAll()
        }
        bounds(strip, 100 + index).let { tap(strip, it.exactCenterX(), it.exactCenterY()) }
        sync()
        layoutAll()
    }

    private fun tapKey(k: Int) {
        val r = RectF()
        editPanel.keyBounds(k, r)
        tap(editPanel, r.centerX(), r.centerY())
        sync()
        layoutAll()
    }

    private fun label(choice: String) = when (choice) {
        ToolbarChoice.EDIT -> R.string.toolbar_edit
        ToolbarChoice.UNDO -> R.string.toolbar_undo
        ToolbarChoice.REDO -> R.string.toolbar_redo
        ToolbarChoice.EMOJI -> R.string.toolbar_emoji
        else -> R.string.toolbar_settings
    }.let { app.getString(it) }

    // ---- the toolbar ----

    @Test
    fun theDefaultToolbarShowsEditUndoRedoEmojiAndSettings() {
        layoutAll()
        for ((i, choice) in ToolbarChoice.DEFAULT.withIndex()) {
            val node = provider(strip).createAccessibilityNodeInfo(100 + i)!!
            assertEquals(label(choice), node.contentDescription.toString())
            assertTrue(bounds(strip, 100 + i).width() > 0, "$choice is on screen")
            assertTrue(bounds(strip, 100 + i).right <= widthPx(), "$choice fits on the cover screen")
        }
        assertFalse(provider(strip).createAccessibilityNodeInfo(101)!!.isEnabled, "nothing to undo yet")
    }

    @Test
    fun theClassicToolbarIsThe0113Toolbar() {
        prefs.toolbarClassic = true
        idle()
        startField()
        layoutAll()
        assertEquals(app.getString(R.string.toolbar_emoji), provider(strip).createAccessibilityNodeInfo(100)!!.contentDescription.toString())
        assertEquals(app.getString(R.string.toolbar_settings), provider(strip).createAccessibilityNodeInfo(101)!!.contentDescription.toString())
        assertEquals(0, bounds(strip, 102).width(), "two buttons only")
        tapToolbar(0)
        assertEquals(View.VISIBLE, emojiPanel.visibility, "Emoji opens the emoji panel as before")
    }

    @Test
    fun undoAndRedoFromTheToolbarTakeBackWords() {
        typeText("see you ")
        assertEquals("see you |", text())
        tapToolbar(1)
        assertEquals("see |", text())
        tapToolbar(1)
        assertEquals("|", text())
        tapToolbar(2)
        assertEquals("see |", text())
    }

    @Test
    fun aPasswordFieldHasNoToolbarAndNoHistory() {
        startField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 9)
        typeText("abc")
        assertTrue(strip.toolbarItems.isEmpty())
    }

    // ---- the editing keys ----

    @Test
    fun editOpensTheKeysInPlaceOfTheLettersAndAbcCloses() {
        val h = layoutAll()
        tapToolbar(0)
        assertEquals(View.VISIBLE, editPanel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        assertEquals(h, layoutAll(), "the keyboard keeps its height")
        assertEquals(true, provider(strip).createAccessibilityNodeInfo(100)!!.isChecked, "Edit shows it is on")
        tapKey(EditingPanelView.KEY_ABC)
        assertEquals(View.GONE, editPanel.visibility)
        assertEquals(View.VISIBLE, keyboard.visibility)
    }

    @Test
    fun theKeysEditTheText() {
        typeText("hello world")
        tapToolbar(0)
        tapKey(EditingPanelView.KEY_LEFT)
        tapKey(EditingPanelView.KEY_LEFT)
        assertEquals("hello wor|ld", text())
        tapKey(EditingPanelView.KEY_SELECT)
        assertTrue(editPanel.selecting)
        tapKey(EditingPanelView.KEY_HOME)
        assertEquals("hello wor", ic.getSelectedText(0)?.toString())
        // typed over (the test field takes text, not key events, so the panel's backspace is checked in EditingToolsTest)
        typeText("J")
        assertEquals("Jld", ic.editable.toString())
        tapKey(EditingPanelView.KEY_UNDO)
        assertEquals("hello world", ic.editable.toString())
    }

    @Test
    fun emojiAndTheEditingKeysNeverShowTogether() {
        tapToolbar(0)
        assertEquals(View.VISIBLE, editPanel.visibility)
        tapToolbar(3)
        assertEquals(View.VISIBLE, emojiPanel.visibility)
        assertEquals(View.GONE, editPanel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        tapToolbar(0)
        assertEquals(View.VISIBLE, editPanel.visibility)
        assertEquals(View.GONE, emojiPanel.visibility)
    }

    @Test
    fun theKeysStayOpenWhenTheWindowIsBuiltAgainAndCloseInANewField() {
        tapToolbar(0)
        root = service.onCreateInputView() as ViewGroup // a fold or unfold
        startField(restarting = true)
        layoutAll()
        assertEquals(View.VISIBLE, editPanel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        startField(fieldId = 4)
        layoutAll()
        assertEquals(View.GONE, editPanel.visibility)
        assertEquals(View.VISIBLE, keyboard.visibility)
    }

    @Test
    fun hidingTheKeyboardClosesTheKeys() {
        tapToolbar(0)
        service.onWindowHidden()
        idle()
        assertEquals(View.GONE, editPanel.visibility)
    }

    @Test
    fun everyKeyHasALabelAndCutCopyUndoAreOnlyOfferedWhenTheyCanAct() {
        tapToolbar(0)
        val p = provider(editPanel)
        for (k in 0 until EditingPanelView.KEY_COUNT) {
            val n = p.createAccessibilityNodeInfo(k)!!
            assertTrue(n.contentDescription.isNotBlank(), "key $k has a label")
            assertTrue(Rect().also { n.getBoundsInParent(it) }.width() > 0, "key $k is on screen")
        }
        assertFalse(p.createAccessibilityNodeInfo(EditingPanelView.KEY_COPY)!!.isEnabled)
        assertFalse(p.createAccessibilityNodeInfo(EditingPanelView.KEY_UNDO)!!.isEnabled)
        assertEquals("android.widget.ToggleButton", p.createAccessibilityNodeInfo(EditingPanelView.KEY_SELECT)!!.className.toString())
        assertEquals(app.getString(R.string.emoji_back_to_letters), p.createAccessibilityNodeInfo(EditingPanelView.KEY_ABC)!!.contentDescription.toString())
        assertTrue(p.performAction(EditingPanelView.KEY_SELECT, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        idle()
        assertTrue(p.createAccessibilityNodeInfo(EditingPanelView.KEY_SELECT)!!.isChecked)
    }

    @Test
    fun oneHandedTheKeysStayOverTheNarrowKeyboard() {
        prefs.oneHanded = true
        idle()
        startField()
        layoutAll()
        val keys = keyArea()
        tapToolbar(0)
        val r = RectF()
        for (k in 0 until EditingPanelView.KEY_COUNT) {
            editPanel.keyBounds(k, r)
            assertTrue(r.left >= keys.left - 8 && r.right <= keys.right + 8, "key $k inside the one-handed keyboard: $r vs $keys")
        }
        assertTrue(keys.width() < widthPx() * 0.95f, "one-handed is narrower")
    }

    @Test
    fun theOneHandedButtonSwitchesItAndShowsItsState() {
        prefs.toolbarItems = listOf(ToolbarChoice.ONE_HANDED, ToolbarChoice.INCOGNITO)
        idle()
        startField()
        tapToolbar(0)
        assertTrue(prefs.oneHanded)
        idle()
        layoutAll()
        assertEquals(true, provider(strip).createAccessibilityNodeInfo(100)!!.isChecked)
        tapToolbar(1)
        assertTrue(prefs.incognitoForce)
    }

    @Test
    fun switchingOneHandedWhileTheKeysAreOpenMovesThemWithTheKeyboard() {
        prefs.toolbarItems = listOf(ToolbarChoice.EDIT, ToolbarChoice.ONE_HANDED)
        idle()
        startField()
        tapToolbar(0)
        val wide = RectF().also { editPanel.keyBounds(EditingPanelView.KEY_ABC, it) }
        tapToolbar(1)
        assertTrue(prefs.oneHanded)
        idle()
        layoutAll()
        assertEquals(View.VISIBLE, editPanel.visibility)
        val keys = keyArea()
        assertTrue(keys.width() < widthPx() * 0.95f, "one-handed is narrower")
        val r = RectF()
        for (k in 0 until EditingPanelView.KEY_COUNT) {
            editPanel.keyBounds(k, r)
            assertTrue(r.left >= keys.left - 8 && r.right <= keys.right + 8, "key $k inside the one-handed keyboard: $r vs $keys")
        }
        editPanel.keyBounds(EditingPanelView.KEY_ABC, r)
        assertTrue(r != wide, "the keys were laid out again")
    }

    // ---- the undo history with the field ----

    private fun logic(): InputLogic {
        val f = KaonInputMethodService::class.java.getDeclaredField("logic")
        f.isAccessible = true
        return f.get(service) as InputLogic
    }

    @Test
    fun aLanguageSwitchKeepsUndo() {
        typeText("see you ")
        assertTrue(logic().canUndo())
        val m = KaonInputMethodService::class.java.declaredMethods.first { it.name == "setLanguage" && it.parameterCount == 2 }
        m.isAccessible = true
        m.invoke(service, prefs.currentLayout, false)
        idle()
        assertTrue(logic().canUndo(), "the history goes on after the globe key")
        tapToolbar(1)
        assertEquals("see |", text())
    }

    @Test
    fun aRestartIntoAnotherWebFieldDoesNotCarryTheHistory() {
        // field A of a web page holds "hello"; the user deletes the word
        attachInputConnection()
        ic.editable!!.append("hello")
        Selection.setSelection(ic.editable!!, 5)
        lastStart = 5
        lastEnd = 5
        service.onStartInputView(
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; fieldId = 3; packageName = "some.app"; initialSelStart = 5; initialSelEnd = 5 },
            false,
        )
        idle()
        assertTrue(logic().deleteWord(1))
        sync()
        assertEquals("|", text())
        assertTrue(logic().canUndo(), "the deletion is held in field A")
        // the focus moves to field B of the same page: a web view restarts input for the same view (same id and type)
        startField(restarting = true)
        assertFalse(logic().canUndo())
        tapToolbar(1)
        assertEquals("|", text(), "undo in B never puts A's text into B")
    }

    @Test
    fun theWindowRebuiltOverTheSameFieldKeepsTheHistory() {
        typeText("see you ")
        service.onConfigurationChanged(app.resources.configuration) // a fold or unfold
        root = service.onCreateInputView() as ViewGroup
        startField(newConnection = false) // the same field, its text as it was
        assertTrue(logic().canUndo())
        tapToolbar(1)
        assertEquals("see |", text())
    }

    @Test
    fun everyChosenButtonFitsOnTheCoverScreen() {
        prefs.toolbarItems = ToolbarChoice.ALL
        idle()
        startField()
        layoutAll()
        for (i in ToolbarChoice.ALL.indices) {
            val b = bounds(strip, 100 + i)
            assertTrue(b.width() > 0 && b.right <= widthPx(), "button $i (${ToolbarChoice.ALL[i]}) on screen: $b of ${widthPx()}")
        }
    }

    @Test
    fun aUserWhoHadTheToolbarOnKeepsItsTwoButtons() {
        // a 0.1.13 user who had switched the toolbar on: only toolbar_button is stored
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().putBoolean(KaonPrefs.Keys.TOOLBAR_BUTTON, true).commit()
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        startField()
        layoutAll()
        assertEquals(app.getString(R.string.toolbar_emoji), provider(strip).createAccessibilityNodeInfo(100)!!.contentDescription.toString())
        assertEquals(app.getString(R.string.toolbar_settings), provider(strip).createAccessibilityNodeInfo(101)!!.contentDescription.toString())
        assertEquals(0, bounds(strip, 102).width(), "two buttons only")
        typeText("hi ")
        assertFalse(logic().canUndo(), "no Undo on that toolbar: nothing typed is held")
    }

    /** The union of the keyboard's keys, in its own coordinates. */
    private fun keyArea(): RectF {
        val kv = keyboard
        val out = RectF()
        val r = Rect()
        for (i in kv.currentLayout!!.keys.indices) if (kv.keyRect(i, r) && !r.isEmpty) {
            if (out.isEmpty) out.set(RectF(r)) else out.union(RectF(r))
        }
        return out
    }

    @Test
    @Config(qualifiers = "w724dp-h800dp-xhdpi")
    fun onTheUnfoldedScreenTheKeysFollowTheSplitHalves() {
        layoutAll()
        assertTrue(keyboard.isSplit, "the inner screen splits under Automatic")
        val keys = keyArea()
        tapToolbar(0)
        fun at(k: Int) = RectF().also { editPanel.keyBounds(k, it) }
        // the left thumb moves, the right one acts
        val moving = listOf(EditingPanelView.KEY_HOME, EditingPanelView.KEY_END, EditingPanelView.KEY_SELECT, EditingPanelView.KEY_SELECT_WORD,
            EditingPanelView.KEY_UP, EditingPanelView.KEY_DOWN, EditingPanelView.KEY_LEFT, EditingPanelView.KEY_RIGHT)
        for (k in 0 until EditingPanelView.KEY_COUNT) {
            val r = at(k)
            if (k in moving) assertTrue(r.right < widthPx() / 2f, "key $k on the left half: $r") else assertTrue(r.left > widthPx() / 2f, "key $k on the right half: $r")
            assertTrue(r.left >= keys.left - 8 && r.right <= keys.right + 8, "key $k over the keys: $r vs $keys")
        }
        val gap = at(EditingPanelView.KEY_SELECT_ALL).left - at(EditingPanelView.KEY_END).right
        assertTrue(gap > 40 * app.resources.displayMetrics.density, "a gap between the halves: $gap")
        // every key is a node of its own for TalkBack
        val p = provider(editPanel)
        val rootNode = p.createAccessibilityNodeInfo(View.NO_ID)!!
        assertEquals(EditingPanelView.KEY_COUNT, rootNode.childCount)
    }

    // ---- pictures for review ----

    @Test
    fun screenshotsOnTheCoverScreen() = screenshots("cover")

    @Test
    @Config(qualifiers = "w724dp-h800dp-xhdpi")
    fun screenshotsOnTheUnfoldedScreen() = screenshots("unfolded")

    private fun screenshots(screen: String) {
        val dir = System.getenv("KAON_SCREENSHOTS")?.let { File(it, "editing").apply { mkdirs() } }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            prefs.themeMode = mode
            prefs.oneHanded = false
            prefs.toolbarClassic = false
            idle()
            startField()
            editingClosed()
            typeText("Hello there ")
            val shots = ArrayList<Pair<String, Bitmap>>()
            shots += "toolbar" to render()
            tapToolbar(0)
            assertEquals(View.VISIBLE, editPanel.visibility)
            shots += "keys" to render()
            tapKey(EditingPanelView.KEY_SELECT_WORD)
            shots += "keys selecting" to render()
            tapKey(EditingPanelView.KEY_ABC)
            prefs.toolbarClassic = true
            idle()
            startField()
            shots += "classic toolbar" to render()
            if (screen == "cover") {
                prefs.toolbarClassic = false
                prefs.oneHanded = true
                idle()
                startField()
                tapToolbar(0)
                shots += "keys one-handed" to render()
                tapKey(EditingPanelView.KEY_ABC)
            }
            for ((name, bmp) in shots) {
                assertEquals(0xFF, bmp.getPixel(bmp.width / 2, bmp.height - 2) ushr 24, "$screen $mode $name is painted")
                dir?.let { File(it, "$screen-${mode.name.lowercase()}-${name.replace(' ', '-')}.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } }
            }
        }
    }

    private fun editingClosed() {
        if (editPanel.visibility == View.VISIBLE) tapKey(EditingPanelView.KEY_ABC)
    }

    private fun render(): Bitmap {
        layoutAll()
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        return bmp
    }
}
