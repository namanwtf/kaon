package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.gesture.FlickPredictors
import io.github.namanwtf.kaon.gesture.NoFlickWords
import io.github.namanwtf.kaon.ime.autofill.AutofillChipRow
import io.github.namanwtf.kaon.ime.autofill.InlineAutofill
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.ToolbarItem
import io.github.namanwtf.kaon.keyboard.VoiceStripStatus
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.util.Locale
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Autofill chips on the bar, in the real service, with stand-in views where the autofill service's own would be (those are
 * drawn by the autofill service in its own process, which a test cannot run): how the request asks for chips in Kaon's look,
 * where the chips go and what steps aside for them, what takes them away, and that the keyboard's own views keep their places.
 * Writes pictures of the bar with chips (light and dark) when `KAON_SCREENSHOTS` is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class InlineAutofillTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup

    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val density get() = app.resources.displayMetrics.density

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        prefs = KaonPrefs.from(app)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
        FlickPredictors.factory = { KaonPrediction.flickPredictor(it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * The keyboard of a build that declares chips (R.bool.kaon_inline_autofill true): this version ships with them off, and
     * these tests keep the chip code working for when they are switched on.
     */
    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        service.chipsDeclared = true
        root = service.onCreateInputView() as ViewGroup
    }

    /** Starts input in a field; with [emptyCaret] the field tells where its caret is (at 0, an empty field), as apps do. */
    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1, emptyCaret: Boolean = false) {
        val c = BaseInputConnection(root, true)
        var k: Class<*>? = service.javaClass
        outer@ while (k != null) {
            for (f in k.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, c)
                    break@outer
                }
            }
            k = k.superclass
        }
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            imeOptions = EditorInfo.IME_ACTION_NEXT
            packageName = "login.app"
            if (emptyCaret) {
                initialSelStart = 0
                initialSelEnd = 0
            }
        }
        startedInput(info)
        service.onStartInputView(info, false)
        idle()
    }

    /** What the system does when input starts in a field, before it asks for chips: the service's current editor info. */
    private fun startedInput(info: EditorInfo) {
        val f = android.inputmethodservice.InputMethodService::class.java.getDeclaredField("mInputEditorInfo")
        f.isAccessible = true
        f.set(service, info)
    }

    /** Two passes, as on a phone: the strip finds the room for the chips in the first, and the row asks for the second. */
    private fun layout(widthPx: Int = 1080) {
        repeat(2) {
            root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            idle()
        }
    }

    /** A stand-in for one chip the autofill service draws: [widthDp] wide, as tall as asked. */
    private class Stand(context: Context, val widthDp: Float, val label: String = "") : View(context) {
        override fun onMeasure(w: Int, h: Int) {
            val d = resources.displayMetrics.density
            setMeasuredDimension((widthDp * d).toInt(), (InlineAutofill.CHIP_HEIGHT_DP * d).toInt())
        }
    }

    private fun chip(widthDp: Float = 120f, pinned: Boolean = false) =
        InlineAutofill.Chip(pinned) { done -> done(Stand(app, widthDp)) }

    private val row: AutofillChipRow? get() = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<AutofillChipRow>().singleOrNull()

    private fun stripCandidates(): List<Candidate> {
        val f = SuggestionStripView::class.java.getDeclaredField("candidates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return f.get(strip) as List<Candidate>
    }

    private fun uiExtras(vararg versions: String) = Bundle().apply {
        putStringArrayList("androidx.autofill.inline.ui.version:key", arrayListOf(*versions))
    }

    // ---- the request ----

    @Test
    fun theRequestAsksForUpToSixChipsInKaonsLookAndOnlyWhenOn() {
        startService()
        field()
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        val request = service.onCreateInlineSuggestionsRequest(extras)
        assertNotNull(request)
        assertEquals(InlineAutofill.MAX_CHIPS, request.maxSuggestionCount)
        assertEquals(InlineAutofill.MAX_CHIPS, request.inlinePresentationSpecs.size)
        val spec = request.inlinePresentationSpecs[0]
        val h = (InlineAutofill.CHIP_HEIGHT_DP * density).toInt()
        assertEquals(h, spec.maxSize.height)
        assertEquals(h, spec.minSize.height)
        assertTrue(spec.maxSize.width <= (InlineAutofill.MAX_WIDTH_DP * density).toInt())
        // on a phone, a chip leaves room for the paste chip and the mic
        assertTrue(spec.maxSize.width <= (app.resources.displayMetrics.widthPixels * InlineAutofill.MAX_WIDTH_SHARE).toInt())
        assertTrue(androidx.autofill.inline.UiVersions.getVersions(spec.style).contains(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1), "styled for the chips the system draws")
        assertEquals(Locale.forLanguageTag("en-US"), request.supportedLocales[0])
        // a version of the system's chips this does not know: no chips, the autofill service's own drop-down
        assertNull(service.onCreateInlineSuggestionsRequest(uiExtras("androidx.autofill.inline.ui.version:v9")))
        // the setting off: no request, as with Kaon 0.1.24
        prefs.inlineAutofill = false
        idle()
        assertNull(service.onCreateInlineSuggestionsRequest(extras))
    }

    @Test
    fun theChipsTakeTheColoursOfTheKeyboardTheme() {
        val t = KeyboardThemes.kaonLight()
        val c = InlineAutofill.coloursOf(t)
        assertEquals(t.specialKeyFill, c.fill)
        assertEquals(t.stripText, c.text)
        val d = InlineAutofill.coloursOf(KeyboardThemes.kaonDark())
        assertTrue(d.fill != c.fill && d.text != c.text, "light and dark differ")
    }

    @Test
    fun theFirstFieldAfterTheServiceStartsGetsChipsInTheChosenTheme() {
        prefs.themeMode = ThemeMode.DARK
        // the service is made, its views are not yet: Android asks for chips before them
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        service.chipsDeclared = true
        startedInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "login.app" })
        val expected = io.github.namanwtf.kaon.keyboard.theme.SystemPalette.resolve(app, prefs)
        assertEquals(InlineAutofill.coloursOf(expected), InlineAutofill.coloursOf(service.chipTheme()), "the chosen theme, not the system's plain chips")
        prefs.themeMode = ThemeMode.LIGHT
        idle()
        assertTrue(InlineAutofill.coloursOf(expected) != InlineAutofill.coloursOf(service.chipTheme()), "read again when a setting changes, until the views exist")
        assertEquals(InlineAutofill.coloursOf(io.github.namanwtf.kaon.keyboard.theme.SystemPalette.resolve(app, prefs)), InlineAutofill.coloursOf(service.chipTheme()))
        assertNotNull(service.onCreateInlineSuggestionsRequest(uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)))
    }

    // ---- the chips on the bar ----

    @Test
    fun chipsGoOverTheSuggestionsAndTheKeyboardsViewsKeepTheirPlaces() {
        startService()
        field()
        assertEquals(4, root.childCount, "no row until chips first arrive (the strip, the keys, the emoji panel, the editing keys)")
        assertTrue(service.autofill.show(listOf(chip(), chip())))
        idle()
        layout()
        val r = assertNotNull(row)
        assertTrue(strip.autofillShown)
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(View.VISIBLE, r.visibility)
        // the keys, the emoji panel and the editing keys keep their indexes; the row is last
        assertTrue(root.getChildAt(1) is KeyboardView)
        assertTrue(root.getChildAt(2) is EmojiPanelView)
        assertTrue(root.getChildAt(3) is io.github.namanwtf.kaon.keyboard.EditingPanelView)
        assertSame(r, root.getChildAt(4))
        // laid over the strip, and taking no room of its own
        assertEquals(strip.top, r.top)
        assertEquals(strip.height, r.height)
        assertEquals(strip.width, r.width)
        val kv = root.getChildAt(1)
        assertEquals(strip.bottom, kv.top, "the keys are where they always were")
        assertEquals(2, r.fitting)
        // the chips sit inside the room the strip gives them
        val first = r.getChildAt(0)
        assertTrue(first.left >= r.paddingLeft && first.right <= r.width - r.paddingRight)
    }

    @Test
    fun aCodeFieldShowsTheStripForTheChipsAndHidesItAgainAfter() {
        startService()
        // a one-time code field: numbers, where the strip is otherwise left empty
        field(InputType.TYPE_CLASS_NUMBER)
        val before = strip.visibility
        assertEquals(View.INVISIBLE, before, "nothing to suggest in a number field, as before")
        service.autofill.show(listOf(chip(pinned = true), chip()))
        idle()
        assertEquals(View.VISIBLE, strip.visibility)
        assertFalse(service.autofill.show(emptyList()), "an empty answer: nothing to show")
        idle()
        assertFalse(strip.autofillShown)
        assertEquals(before, strip.visibility, "the strip as it was before the chips")
        assertEquals(View.GONE, row?.visibility)
    }

    @Test
    fun theSuggestionsStepAsideAndComeBack() {
        // the flick-up words load on a thread of their own and, once in, ask the bar again ("askAgain" in the service): with
        // nothing typed that answer is no suggestions, which would land on the strip between the lines below whenever the load
        // ends late and replace the suggestions this test hands it. The flick words are not what this test is about.
        FlickPredictors.factory = { NoFlickWords }
        startService()
        field()
        service.onSuggestions(listOf(Candidate("hello", CandidateKind.TYPED), Candidate("help", CandidateKind.COMPLETION)))
        assertEquals(2, stripCandidates().size)
        service.autofill.show(listOf(chip()))
        idle()
        assertEquals(emptyList(), stripCandidates(), "not drawn, not tappable, not read out while chips are shown")
        service.onSuggestions(listOf(Candidate("hello", CandidateKind.TYPED)))
        assertEquals(emptyList(), stripCandidates())
        service.autofill.show(emptyList())
        idle()
        assertEquals(listOf("hello"), stripCandidates().map { it.text }, "the latest suggestions are back")
    }

    private fun logic(): InputLogic =
        KaonInputMethodService::class.java.getDeclaredField("logic").apply { isAccessible = true }.get(service) as InputLogic

    /** Suggestions that auto-correct "teh" to "the" (the stub corrects nothing). */
    private class Correcting : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> {
            val typed = request.composing
            if (typed.isEmpty()) return emptyList()
            val out = arrayListOf(Candidate(typed, CandidateKind.TYPED))
            if (typed.lowercase() == "teh") out += Candidate("the", CandidateKind.CORRECTION, autoCorrect = true)
            if (typed.lowercase() == "bw") out += Candidate("Best wishes", CandidateKind.SHORTCUT)
            if (typed.lowercase() == "me") out += Candidate("Meghan Rao", CandidateKind.SHORTCUT)
            return out
        }
    }

    private fun typeAndCheck(word: String): Boolean {
        for (ch in word) logic().onText(ch.toString())
        idle()
        layout()
        return service.autofill.shown
    }

    private fun deleteAndCheck(): Boolean {
        logic().onDelete(0)
        idle()
        layout()
        return service.autofill.shown
    }

    @Test
    fun theChipsStepAsideOnlyWhileTheBarHoldsACorrectionTheyWouldHide() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        // a message: its words are corrected on space, and the correction must be seen (and its chips come once something is
        // typed: here after the first letter)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, emptyCaret = true)
        assertFalse(typeAndCheck("t"))
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertTrue(typeAndCheck("e"), "nothing to hide yet: the chips stay")
        assertFalse(typeAndCheck("h"), "\"teh\" would be corrected: the chips step aside so it is seen")
        assertFalse(strip.autofillShown)
        assertEquals(View.GONE, row!!.visibility)
        assertFalse(typeAndCheck("x"), "and stay aside while the word grows, with no flicker")
        assertFalse(deleteAndCheck(), "back to \"teh\": still a correction")
        assertTrue(deleteAndCheck(), "\"te\" has nothing to correct: the chips come back")
        assertEquals(View.VISIBLE, row!!.visibility)
        assertFalse(typeAndCheck("h"))
        logic().onSpace()
        idle()
        layout()
        assertTrue(service.autofill.shown, "the word is done: the chips are back")
        assertEquals(View.VISIBLE, row!!.visibility)
    }

    @Test
    fun aSingleLineFieldKeepsItsChipsForACorrectionButNotForAShortcut() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        // a login's username in a plain text box: it may auto-correct, and it never gets a space
        field(InputType.TYPE_CLASS_TEXT)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertTrue(typeAndCheck("teh"), "a correction on the bar: the password manager's chips stay")
        assertTrue(stripCandidates().isEmpty(), "and the chips are what is shown")
        for (i in 0 until 3) logic().onDelete(0)
        idle()
        assertFalse(typeAndCheck("bw"), "the user's own shortcut: the chips step aside so it can be picked")
        assertTrue(typeAndCheck("x"), "\"bwx\" is not a shortcut: in a single line the chips come back at once")
        assertFalse(deleteAndCheck(), "back to \"bw\": aside again")
        assertTrue(deleteAndCheck(), "no shortcut for \"b\": the chips come back")
    }

    @Test
    fun aUsernameThatStartsWithAShortShortcutKeepsItsChips() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        field(InputType.TYPE_CLASS_TEXT)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        // the user has a shortcut "me"; their username is "meghan"
        assertTrue(typeAndCheck("m"))
        assertFalse(typeAndCheck("e"), "\"me\" is a shortcut: the chips step aside for it")
        for (ch in "ghan") assertTrue(typeAndCheck(ch.toString()), "typing on past the shortcut (\"me$ch...\"): the chips are back")
        assertEquals(View.VISIBLE, row!!.visibility)
        // in a message the chips would stay aside while the word grows
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, fieldId = 2, emptyCaret = true)
        assertFalse(typeAndCheck("m"), "a message: no chips before something is typed")
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertTrue(service.autofill.shown)
        assertFalse(typeAndCheck("e"))
        assertFalse(typeAndCheck("ghan"), "multi-line: aside until the word is done")
    }

    /**
     * The bar is asked again for the same word whenever something the keyboard reads in the background comes in (the
     * dictionary, the learned details, your words and shortcuts), at any moment while a word is typed. Such a refresh changes
     * nothing the user did: chips that stood aside for the word stay aside, and only a deletion checks again.
     */
    @Test
    fun aRefreshOfTheSameWordLeavesTheChipsWhereTheyAre() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        // a message: aside for the shortcut "me", and while "meghan" grows from it
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, emptyCaret = true)
        assertFalse(typeAndCheck("m"))
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertFalse(typeAndCheck("e"))
        assertFalse(typeAndCheck("gh"))
        logic().refresh()
        idle()
        assertFalse(service.autofill.shown, "\"megh\" asked again: still aside")
        assertFalse(typeAndCheck("an"))
        logic().refresh()
        idle()
        assertFalse(service.autofill.shown, "\"meghan\" asked again: still aside")
        assertTrue(deleteAndCheck(), "a deletion checks again: \"megha\" holds nothing the chips would hide")
        logic().refresh()
        idle()
        assertTrue(service.autofill.shown, "and a refresh of that word leaves them shown")
        // a correction in a message: aside for "teh", and still aside when "teh" is asked again
        logic().onSpace()
        idle()
        assertFalse(typeAndCheck("teh"))
        logic().refresh()
        idle()
        assertFalse(service.autofill.shown, "\"teh\" asked again: still aside")
        // in a single line a refresh changes nothing either: the chips stay for a word that is no shortcut
        field(InputType.TYPE_CLASS_TEXT, fieldId = 2)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertFalse(typeAndCheck("me"))
        logic().refresh()
        idle()
        assertFalse(service.autofill.shown, "\"me\" asked again: still aside, it is still a shortcut")
        assertTrue(typeAndCheck("g"))
        logic().refresh()
        idle()
        assertTrue(service.autofill.shown, "\"meg\" asked again: still shown")
    }

    @Test
    fun theChipsStayWhileTypingWhereNothingWouldBeHidden() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        val fields = listOf(
            "name" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME),
            "username" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
        )
        for ((i, f) in fields.withIndex()) {
            field(f.second, fieldId = 10 + i)
            service.autofill.show(listOf(chip()))
            idle()
            layout()
            assertTrue(typeAndCheck("teh"), "${f.first} field: the chips stay")
        }
        // an address field auto-corrects, but it is a single line: the chips stay, as for a username
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS, fieldId = 20)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertTrue(typeAndCheck("main"), "address field, a word with nothing to correct: the chips stay")
        logic().onSpace()
        idle()
        assertTrue(typeAndCheck("teh"), "address field, a word that space would correct: the chips stay")
        // a multi-line address does show its correction
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE, fieldId = 21)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertFalse(typeAndCheck("teh"), "multi-line address field, a word that space would correct: it is shown")
        // and with suggestions off, in a plain text field
        prefs.suggestions = false
        idle()
        field(fieldId = 30)
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertTrue(typeAndCheck("teh"), "suggestions off: nothing on the bar to hide")
    }

    /** An answer of the system, made with its test factories: suggestions with nothing behind them, of [heightPx]. */
    private fun response(n: Int, heightPx: Int, pinned: Boolean = false): android.view.inputmethod.InlineSuggestionsResponse {
        val spec = android.widget.inline.InlinePresentationSpec.Builder(android.util.Size(1, heightPx), android.util.Size(500, heightPx)).build()
        val infoFactory = android.view.inputmethod.InlineSuggestionInfo::class.java.declaredMethods.first { it.name == "newInlineSuggestionInfo" }
        // (spec, source, autofill hints, type, pinned, ...): the first string is the source, the second the type
        val strings = ArrayDeque(listOf(android.view.inputmethod.InlineSuggestionInfo.SOURCE_AUTOFILL, android.view.inputmethod.InlineSuggestionInfo.TYPE_SUGGESTION))
        val args = infoFactory.parameterTypes.map { t ->
            when (t) {
                android.widget.inline.InlinePresentationSpec::class.java -> spec
                String::class.java -> strings.removeFirstOrNull()
                Array<String>::class.java -> arrayOf<String>()
                java.lang.Boolean.TYPE -> pinned
                else -> null
            }
        }.toTypedArray()
        val info = infoFactory.invoke(null, *args)
        val one = android.view.inputmethod.InlineSuggestion::class.java.declaredMethods.first { it.name == "newInlineSuggestion" }
        val list = List(n) { one.invoke(null, info) }
        val make = android.view.inputmethod.InlineSuggestionsResponse::class.java.declaredMethods.first { it.name == "newInlineSuggestionsResponse" }
        return make.invoke(null, list) as android.view.inputmethod.InlineSuggestionsResponse
    }

    @Test
    fun anAnswerMadeForAnotherScreenDensityIsMadeAtItsOwnSpecsHeight() {
        startService()
        field()
        val asked = ArrayList<android.util.Size>()
        service.autofill.inflater = { _, size, done ->
            asked += size
            done(Stand(app, 120f))
        }
        // the chips' height of the spec is not what the screen's density gives now (it changed between request and answer)
        val odd = (InlineAutofill.CHIP_HEIGHT_DP * density).toInt() + 17
        assertTrue(service.onInlineSuggestionsResponse(response(2, odd)))
        idle()
        assertEquals(List(2) { android.util.Size(ViewGroup.LayoutParams.WRAP_CONTENT, odd) }, asked)
        assertTrue(service.autofill.shown)
        // and a chip that cannot be made is left out, never a crash of the keyboard
        service.autofill.inflater = { _, _, _ -> throw IllegalArgumentException("not within the spec") }
        service.onInlineSuggestionsResponse(response(1, odd))
        idle()
        assertFalse(service.autofill.shown)
    }

    @Test
    fun chipsThatArriveWhileTheBarIsCoveredShowWhenItIsFree() {
        startService()
        field()
        layout()
        service.autofill.inflater = { _, _, done -> done(Stand(app, 120f)) }
        strip.toolbarItems = listOf(ToolbarItem(1, "Settings", R.drawable.ic_tb_toggle))
        strip.toolbarOpen = true
        // the answer arrives while the toolbar is open: kept, not shown
        assertTrue(service.onInlineSuggestionsResponse(response(1, (InlineAutofill.CHIP_HEIGHT_DP * density).toInt())))
        idle()
        layout()
        assertTrue(service.autofill.shown, "kept")
        assertEquals(View.GONE, row!!.visibility, "covered by the toolbar")
        strip.toolbarOpen = false
        idle()
        layout()
        assertEquals(View.VISIBLE, row!!.visibility, "shown once the toolbar is closed")
        assertEquals(1, row!!.fitting)
    }

    @Test
    fun theRequestIsAnsweredNoWhereChipsCannotHelp() {
        startService()
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        // a field without a text editor (a spinner, a custom view): no keys, so nowhere for chips
        startedInput(EditorInfo().apply { inputType = InputType.TYPE_NULL; packageName = "login.app" })
        assertNull(service.onCreateInlineSuggestionsRequest(extras))
        // a text field: chips
        startedInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "login.app" })
        assertNotNull(service.onCreateInlineSuggestionsRequest(extras))
        prefs.inlineAutofill = false
        idle()
        assertNull(service.onCreateInlineSuggestionsRequest(extras), "off: no, at once")
    }

    @Test
    fun aPasswordFieldGetsChipsAtOnceLikeTheRestOfItsLoginForm() {
        startService()
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        // one autofill session covers the whole login form: its password field asks for chips like its username, so the form
        // never ends up with chips for one field and the service's list for the other
        val passwords = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )
        for ((i, t) in passwords.withIndex()) {
            startedInput(EditorInfo().apply { inputType = t; packageName = "login.app" })
            assertNotNull(service.onCreateInlineSuggestionsRequest(extras), "password field $t: chips")
            field(t, fieldId = 60 + i, emptyCaret = true)
            countMade()
            assertTrue(answer(1))
            assertTrue(service.autofill.shown, "password field $t: chips when it is opened")
            service.onFinishInputView(true)
        }
    }

    private val chipHeight get() = (InlineAutofill.CHIP_HEIGHT_DP * density).toInt()

    /** Makes stand-ins for the views of the answers that follow, and counts how many were asked for. */
    private fun countMade(): IntArray {
        val made = IntArray(1)
        service.autofill.inflater = { _, _, done ->
            made[0]++
            done(Stand(app, 120f))
        }
        return made
    }

    /** The system's answer for the field as it is now (it filters the service's entries by the field's text), with [n] chips. */
    private fun answer(n: Int): Boolean {
        val holds = service.onInlineSuggestionsResponse(response(n, chipHeight))
        idle()
        layout()
        return holds
    }

    @Test
    fun aMessageFieldShowsNoChipsWhenOpenedAndOnlyOnceSomethingIsTyped() {
        startService()
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, emptyCaret = true)
        val made = countMade()
        // opened: the service answers with all its entries, for an empty field. Nothing shows, and no view is even made.
        assertTrue(answer(2), "the answer holds chips")
        assertFalse(service.autofill.shown, "a message: no chips when it is opened")
        assertFalse(strip.autofillShown)
        assertEquals(0, made[0], "the views of a dropped answer are never made")
        assertTrue(row == null || row!!.visibility == View.GONE)
        // a letter typed: the answer for the empty field is not brought back
        logic().onText("a")
        idle()
        layout()
        assertFalse(service.autofill.shown, "the answer made for the empty field stays dropped")
        // Android's new answer for "a": the service still has chips for it, so they show
        assertTrue(answer(1))
        assertTrue(service.autofill.shown, "typed, and the service still offers chips for it")
        assertEquals(View.VISIBLE, row!!.visibility)
        assertEquals(1, made[0])
        // the service has nothing for what is typed now: an empty answer takes them away
        logic().onText("x")
        assertFalse(answer(0))
        assertFalse(service.autofill.shown, "nothing offered for \"ax\": no chips")
        // back to an empty field: the chips wait again, and the answer for the empty field is dropped
        logic().onDelete(0)
        logic().onDelete(0)
        idle()
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "empty again: no chips")
        logic().onText("b")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        // leaving the field and opening another message: none at first again
        service.onFinishInputView(true)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, fieldId = 2, emptyCaret = true)
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "a new message: no chips when it is opened")
    }

    @Test
    fun aMessageThatAlreadyHoldsTextShowsNoChipsUntilTheUserTypes() {
        startService()
        // a draft: the field opens with text in it, but nothing has been typed in this visit
        val c = BaseInputConnection(root, true)
        c.commitText("Hello", 1)
        var k: Class<*>? = service.javaClass
        outer@ while (k != null) {
            for (f in k.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, c)
                    break@outer
                }
            }
            k = k.superclass
        }
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
            fieldId = 3
            packageName = "chat.app"
            initialSelStart = 5
            initialSelEnd = 5
        }
        startedInput(info)
        service.onStartInputView(info, false)
        idle()
        countMade()
        assertTrue(answer(1))
        assertFalse(service.autofill.shown, "a short message field: no chips when it is opened, even with text in it")
        logic().onText(" ")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown, "typed in: chips while the service offers them")
    }

    @Test
    fun loginAndPersonalDetailFieldsShowChipsAtOnce() {
        startService()
        val fields = listOf(
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "web email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS),
            "phone" to InputType.TYPE_CLASS_PHONE,
            "address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE),
            "name" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME),
            "web address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "username (a single line the service answers for)" to InputType.TYPE_CLASS_TEXT,
            "web form's text box" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT),
            "one-time code" to InputType.TYPE_CLASS_NUMBER,
        )
        for ((i, f) in fields.withIndex()) {
            field(f.second, fieldId = 40 + i, emptyCaret = true)
            countMade()
            assertTrue(answer(2))
            assertTrue(service.autofill.shown, "${f.first} field: chips as soon as the service offers them")
            service.onFinishInputView(true)
        }
    }

    @Test
    fun inAMessageTheChipsNeverComeUpOverTheWordsAutoCorrection() {
        SuggestionProviders.factory = { Correcting() }
        startService()
        // a short message (single line): prose, so its corrections are seen as in a multi-line message
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, emptyCaret = true)
        countMade()
        logic().onText("t")
        logic().onText("e")
        logic().onText("h")
        idle()
        // "teh" would be corrected: the service's answer for it arrives, and does not cover the correction
        assertTrue(answer(1))
        assertFalse(service.autofill.shown, "the chips do not come up over the correction")
        assertTrue(stripCandidates().any { it.autoCorrect }, "the correction stays on the bar")
        // the word grows: still aside, with each new answer
        logic().onText("x")
        assertTrue(answer(1))
        assertFalse(service.autofill.shown, "aside while the word grows")
    }

    private val message = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    /** The text box the app gives the keyboard (kept across a rotation, as the app's own view is). */
    private var connection: BaseInputConnection? = null

    /**
     * Starts input in a field holding [text], whose caret the app reports at [sel] (-1: unknown); [info] again (the same
     * object) for a restart or a rotation.
     */
    private fun open(
        inputType: Int = message, fieldId: Int = 1, text: String = "", sel: Int = text.length, hint: String? = null,
        imeOptions: Int = EditorInfo.IME_ACTION_NONE, restarting: Boolean = false, info: EditorInfo? = null,
    ): EditorInfo {
        if (info == null) {
            val c = BaseInputConnection(root, true)
            if (text.isNotEmpty()) c.commitText(text, 1)
            connection = c
        }
        val c = connection!!
        var k: Class<*>? = service.javaClass
        outer@ while (k != null) {
            for (f in k.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, c)
                    break@outer
                }
            }
            k = k.superclass
        }
        val e = info ?: EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            this.imeOptions = imeOptions
            packageName = "chat.app"
            hintText = hint
            initialSelStart = sel
            initialSelEnd = sel
        }
        startedInput(e)
        service.onStartInputView(e, restarting)
        idle()
        layout()
        return e
    }

    /** A rotation or a fold: the system rebuilds the keyboard's window and starts the same field again, with the same info. */
    private fun rotate(info: EditorInfo) {
        service.onConfigurationChanged(android.content.res.Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        open(info = info)
    }

    /** What the app reports after the text or the caret changed: the caret at [sel], the word being typed from [compStart]. */
    private fun report(sel: Int, compStart: Int = -1, compEnd: Int = -1) {
        service.onUpdateSelection(-1, -1, sel, sel, compStart, compEnd)
        idle()
        layout()
    }

    @Test
    fun aDraftDeletedToEmptyStaysWithoutChipsAfterARotation() {
        startService()
        countMade()
        val info = open(text = "Hi") // a draft: the field's info says the caret is after "Hi"
        logic().onDelete(0)
        logic().onDelete(0)
        report(0) // the app: the field is empty now
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "empty: no chips")
        rotate(info) // the same info, whose caret is still after "Hi"
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "still empty after the rotation: the old info's caret is not taken")
    }

    @Test
    fun typedTextKeepsItsChipsThroughARotation() {
        startService()
        countMade()
        val info = open(sel = 0)
        logic().onText("h")
        logic().onText("i")
        report(2, 0, 2)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        rotate(info) // the info still says the field is empty
        assertTrue(service.autofill.shown, "the chips stay on the new views")
        assertEquals(View.VISIBLE, row!!.visibility)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown, "and the next answer shows too")
    }

    @Test
    fun aFieldThatNeverSaysWhereItsCaretIsWaitsUnlessAWordIsBeingTyped() {
        startService()
        countMade()
        open(sel = -1)
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "opened: no chips")
        logic().onText("a")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown, "a word is being typed: there is text")
        logic().onSpace()
        idle()
        assertTrue(answer(1))
        assertFalse(service.autofill.shown, "the word is done and the caret is unknown: the chips wait")
        report(2)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown, "the app said where the caret is: text before it, so the chips show")
    }

    @Test
    fun movingTheCaretToTheStartAndBackBringsTheChipsBack() {
        startService()
        val made = countMade()
        open(sel = 0)
        logic().onText("a")
        logic().onText("b")
        report(2, 0, 2)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        report(0) // the user put the caret before "ab"
        assertFalse(service.autofill.shown, "nothing before the caret: the chips wait")
        report(2) // and after it again
        assertTrue(service.autofill.shown, "the same text: the chips are back at once, with no new answer")
        assertEquals(1, made[0])
        // but once the text has changed, the chips held for the old text are not brought back
        report(0)
        logic().onText("x")
        idle()
        assertFalse(service.autofill.shown, "a letter typed at the start: the chips held for \"ab\" do not come back")
        logic().onDelete(0)
        report(2)
        assertFalse(service.autofill.shown, "the text changed meanwhile: the next answer brings the chips")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
    }

    private fun editKey(key: Int) {
        val tools = KaonInputMethodService::class.java.getDeclaredField("editing").apply { isAccessible = true }.get(service) as EditingTools
        tools.onEditKey(key, 0)
        idle()
    }

    @Test
    fun theToolbarsCaretKeysMoveTheCaretWithoutChangingTheText() {
        startService()
        val made = countMade()
        open(sel = 0)
        logic().onText("a")
        logic().onText("b")
        report(2, 0, 2)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        // the toolbar's Home and End keys: the caret to the start of the line and back, the text as it was
        editKey(io.github.namanwtf.kaon.keyboard.EditingPanelView.KEY_HOME)
        report(0)
        assertFalse(service.autofill.shown, "nothing before the caret: the chips wait")
        editKey(io.github.namanwtf.kaon.keyboard.EditingPanelView.KEY_END)
        report(2)
        assertTrue(service.autofill.shown, "a caret key changes no text: the chips are back with no new answer")
        assertEquals(1, made[0])
    }

    @Test
    fun aFieldTheAppClearsLosesItsChips() {
        startService()
        countMade()
        open(sel = 0)
        logic().onText("h")
        logic().onText("i")
        report(2, 0, 2)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        // the message is sent: the app empties the field
        report(0)
        assertFalse(service.autofill.shown, "empty: the chips go")
        // Android's answer for the empty field: all of the service's entries, dropped
        assertTrue(answer(2))
        assertFalse(service.autofill.shown)
        // the next message: a letter typed, and its own answer brings chips again, never the old ones before it
        logic().onText("o")
        idle()
        assertFalse(service.autofill.shown, "nothing held from before the field was emptied")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
    }

    @Test
    fun anotherFieldTakesTheChipsAwayEvenWithoutTheOldOneFinishing() {
        startService()
        countMade()
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, fieldId = 1)
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        // the app moves the focus on and the system starts the next field directly
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME, fieldId = 2)
        assertFalse(service.autofill.shown, "the old field's chips are gone")
        // a restart of the same field keeps them
        assertTrue(answer(1))
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME, fieldId = 2, restarting = true)
        assertTrue(service.autofill.shown, "the same field going on keeps its chips")
    }

    @Test
    fun aWebPagesOtherTextBoxInTheSameViewStartsAfresh() {
        startService()
        countMade()
        // two text areas of one web page share the view, its id and kind; the page's placeholders tell them apart
        open(fieldId = 7, sel = 0, hint = "Comment")
        logic().onText("a")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        open(fieldId = 7, sel = 0, hint = "Reply", restarting = true)
        assertFalse(service.autofill.shown, "the other text box: the chips are gone")
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "and it waits for typing afresh")
        // the same text box restarted (the page re-reading it) goes on
        logic().onText("b")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        open(fieldId = 7, sel = 1, hint = "Reply", restarting = true)
        assertTrue(service.autofill.shown, "the same text box going on keeps them")
    }

    @Test
    fun aSearchBoxShowsChipsOnlyOnceSomethingIsTyped() {
        startService()
        countMade()
        open(InputType.TYPE_CLASS_TEXT, imeOptions = EditorInfo.IME_ACTION_SEARCH, sel = 0)
        assertTrue(answer(2))
        assertFalse(service.autofill.shown, "a search box: no chips when it is opened")
        logic().onText("a")
        assertTrue(answer(1))
        assertTrue(service.autofill.shown)
        // a plain single line with another action (a username) shows them at once
        open(InputType.TYPE_CLASS_TEXT, fieldId = 2, imeOptions = EditorInfo.IME_ACTION_NEXT, sel = 0)
        assertTrue(answer(2))
        assertTrue(service.autofill.shown)
    }

    @Test
    @Config(sdk = [30])
    fun onAndroid11ProseAndSearchBoxesKeepTheServicesOwnList() {
        startService()
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        for (e in listOf(
            EditorInfo().apply { inputType = message },
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE },
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH },
        )) {
            startedInput(e.apply { packageName = "chat.app" })
            assertNull(service.onCreateInlineSuggestionsRequest(extras), "Android 11, ${e.inputType}: the service's own list, as before")
        }
        for (t in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT,
        )) {
            startedInput(EditorInfo().apply { inputType = t; packageName = "login.app" })
            assertNotNull(service.onCreateInlineSuggestionsRequest(extras), "Android 11, $t: chips")
        }
    }

    @Test
    fun fromAndroid12ProseAsksForChips() {
        startService()
        startedInput(EditorInfo().apply { inputType = message; packageName = "chat.app" })
        assertNotNull(service.onCreateInlineSuggestionsRequest(uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)))
    }

    @Test
    fun theShippedBuildAsksForChipsOnlyWithTheSwitchOn() {
        // the build as it ships (the chips declared by R.bool.kaon_inline_autofill), not forced by the test
        assertTrue(InlineAutofill.declared(app), "this version ships the chips")
        assertTrue(prefs.inlineAutofill, "on by default: the setting was never shown before, so nobody chose it")
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        assertTrue(service.chipsDeclared)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        assertNotNull(service.onCreateInlineSuggestionsRequest(extras))
        // off: no request at all, so the autofill service shows its own list under the field, as with Kaon 0.1.24
        prefs.inlineAutofill = false
        idle()
        assertNull(service.onCreateInlineSuggestionsRequest(extras))
        assertFalse(service.autofill.shown)
    }

    @Test
    @Config(sdk = [33])
    fun withTalkBackBelowAndroid14TheServiceKeepsItsList() {
        startService()
        field()
        val extras = uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)
        assertNotNull(service.onCreateInlineSuggestionsRequest(extras))
        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        shadowOf(am).setTouchExplorationEnabled(true)
        assertNull(service.onCreateInlineSuggestionsRequest(extras))
        shadowOf(am).setTouchExplorationEnabled(false)
    }

    @Test
    fun withTalkBackFromAndroid14AndroidItselfKeepsTheList() {
        // (from 14 Android does not ask a keyboard that does not declare touch exploration; Kaon does not check again)
        startService()
        field()
        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        shadowOf(am).setTouchExplorationEnabled(true)
        assertNotNull(service.onCreateInlineSuggestionsRequest(uiExtras(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1)))
        shadowOf(am).setTouchExplorationEnabled(false)
        assertNull(inputMethodReference(android.R.attr.supportsInlineSuggestionsWithTouchExploration))
    }

    @Test
    fun theKeyboardsShortcutsAreNotOfferedWhileThePhoneIsLocked() {
        startService()
        val shortcuts = logic().shortcuts!!
        val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        shadowOf(keyguard).setKeyguardLocked(false)
        assertFalse(shortcuts.locked())
        shadowOf(keyguard).setKeyguardLocked(true)
        assertTrue(shortcuts.locked(), "the shortcuts ask the same lock as the personal details")
        shadowOf(keyguard).setKeyguardLocked(false)
    }

    @Test
    fun theKeyboardTellsAndroidItCanShowAutofillChips() {
        // only in a build that ships the chips (this version does not: see AutofillChipsOffTest)
        org.junit.Assume.assumeTrue(InlineAutofill.declared(app))
        // without this attribute Android never asks for chips at all (and the setting would do nothing); it comes from one bool,
        // which also shows the setting
        assertEquals(R.bool.kaon_inline_autofill, inputMethodReference(android.R.attr.supportsInlineSuggestions), "method.xml: android:supportsInlineSuggestions=\"@bool/kaon_inline_autofill\"")
        assertTrue(app.resources.getBoolean(R.bool.kaon_inline_autofill))
        assertTrue(InlineAutofill.declared(app))
        // as Android reads it (InputMethodInfo: obtainAttributes, then TypedArray.getBoolean, which resolves the reference)
        val parser = app.resources.getXml(R.xml.method)
        while (parser.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
        val a = app.resources.obtainAttributes(android.util.Xml.asAttributeSet(parser), intArrayOf(android.R.attr.supportsInlineSuggestions))
        assertTrue(a.getBoolean(0, false))
        a.recycle()
        // and not with TalkBack: there the autofill service's own list stays
        assertNull(inputMethodReference(android.R.attr.supportsInlineSuggestionsWithTouchExploration))
        // the service's meta-data in the merged manifest points at that file
        val pm = app.packageManager
        val info = pm.getServiceInfo(android.content.ComponentName(app, KaonInputMethodService::class.java), android.content.pm.PackageManager.GET_META_DATA)
        assertEquals(R.xml.method, info.metaData.getInt("android.view.im"))
        // the setting is found by the settings search where the chips are declared
        val entry = io.github.namanwtf.kaon.ui.state.SettingsRegistry.entries.single { it.id == "typing.inline_autofill" }
        assertTrue(entry.available(io.github.namanwtf.kaon.ui.state.SearchEnv(34, false, app)))
    }

    /** The resource [attr] refers to on the `input-method` element of method.xml, or null when it is not there. */
    private fun inputMethodReference(attr: Int): Int? {
        val parser = app.resources.getXml(R.xml.method)
        while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG || parser.name != "input-method") continue
            for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeNameResource(i) == attr) return parser.getAttributeResourceValue(i, 0)
            }
            return null
        }
        return null
    }

    @Test
    fun leavingTheFieldOrTurningTheSettingOffTakesTheChipsAway() {
        startService()
        field()
        service.autofill.show(listOf(chip()))
        idle()
        assertTrue(service.autofill.shown)
        service.onFinishInputView(true)
        idle()
        assertFalse(service.autofill.shown)
        assertFalse(strip.autofillShown)
        field(fieldId = 2)
        service.autofill.show(listOf(chip()))
        idle()
        assertTrue(service.autofill.shown)
        prefs.inlineAutofill = false
        idle()
        assertFalse(service.autofill.shown, "the setting off takes them away at once")
    }

    @Test
    fun aLateAnswerIsDropped() {
        startService()
        field()
        var late: ((View?) -> Unit)? = null
        service.autofill.show(listOf(InlineAutofill.Chip(false) { done -> late = done }))
        assertFalse(service.autofill.shown, "nothing until its views are made")
        service.autofill.show(listOf(chip(80f)))
        idle()
        late!!(Stand(app, 300f))
        idle()
        layout()
        assertEquals(1, row!!.childCount)
        assertEquals(80f, (row!!.getChildAt(0) as Stand).widthDp)
    }

    @Test
    fun pinnedChipsComeFirstAndOnlyWholeChipsAreShown() {
        startService()
        field()
        service.autofill.show(List(5) { chip(150f) } + chip(40f, pinned = true))
        idle()
        layout()
        val r = row!!
        assertEquals(40f, (r.getChildAt(0) as Stand).widthDp, "pinned first")
        assertTrue(r.fitting in 1 until 6, "not all fit on a phone: ${r.fitting}")
        for (i in 0 until r.childCount) {
            val c = r.getChildAt(i)
            if (i < r.fitting) assertTrue(c.right <= r.width - r.paddingRight, "chip $i is whole") else assertEquals(0, c.width, "chip $i is not shown")
        }
        service.autofill.show(List(9) { chip(30f) })
        idle()
        assertEquals(InlineAutofill.MAX_CHIPS, row!!.childCount)
    }

    @Test
    fun theChipsStayClearOfThePasteChipTheUndoChipAndTheMicrophone() {
        startService()
        field()
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        val plain = row!!.paddingLeft to row!!.paddingRight
        strip.setClip("copied text")
        strip.showUndo("Undo")
        strip.micShown = true
        idle()
        layout()
        assertTrue(row!!.paddingLeft > plain.first, "after the paste chip")
        assertTrue(row!!.paddingRight > plain.second, "before the Undo chip and the microphone")
    }

    @Test
    fun anOpenToolbarAndTheVoiceStatusCoverTheChips() {
        startService()
        field()
        service.autofill.show(listOf(chip()))
        idle()
        layout()
        assertEquals(View.VISIBLE, row!!.visibility)
        strip.toolbarItems = listOf(ToolbarItem(1, "Settings", R.drawable.ic_tb_toggle))
        strip.toolbarOpen = true
        assertEquals(View.GONE, row!!.visibility)
        strip.toolbarOpen = false
        assertEquals(View.VISIBLE, row!!.visibility, "the toggle stays; the chips are back beside it")
        strip.setVoiceStatus(VoiceStripStatus("Listening", transcript = false))
        assertEquals(View.GONE, row!!.visibility)
        strip.setVoiceStatus(null)
        assertEquals(View.VISIBLE, row!!.visibility)
    }

    @Test
    fun theChipsMoveOntoTheNewViewsAfterAFoldOrUnfold() {
        startService()
        field()
        service.autofill.show(listOf(chip(), chip()))
        idle()
        val old = row!!
        val views = (0 until old.childCount).map { old.getChildAt(it) }
        // the system rebuilds the keyboard's window and starts the same field again (as new, although it is the same)
        service.onConfigurationChanged(android.content.res.Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        field()
        idle()
        layout()
        val now = row!!
        assertTrue(now !== old)
        assertEquals(views, (0 until now.childCount).map { now.getChildAt(it) })
        assertTrue(strip.autofillShown)
        assertEquals(0, old.childCount)
        assertTrue(root.getChildAt(1) is KeyboardView)
    }

    @Test
    fun aRightToLeftLanguageStartsTheChipsOnTheRight() {
        startService()
        field()
        service.autofill.show(listOf(chip(), chip()))
        idle()
        strip.rtl = true
        layout()
        val r = row!!
        assertTrue(r.rtl)
        assertTrue(r.getChildAt(0).left > r.getChildAt(1).left)
        assertTrue(r.getChildAt(0).right <= r.width - r.paddingRight)
    }

    // ---- pictures for review (only when KAON_SCREENSHOTS is set) ----

    /** What an autofill service draws with Kaon's style, near enough to judge the look: a pill, an icon dot, a title, a subtitle. */
    private class MockChip(context: Context, val title: String, val subtitle: String, val colours: InlineAutofill.Colours, val iconOnly: Boolean = false) : View(context) {
        private val d = context.resources.displayMetrics.density
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * d }
        private val s = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * d }
        // like a real service: never wider than the request allows, the title cut short with an ellipsis
        private val most = minOf(InlineAutofill.MAX_WIDTH_DP * d, context.resources.displayMetrics.widthPixels * InlineAutofill.MAX_WIDTH_SHARE)
        private val shownTitle: String = run {
            var t = title
            while (t.length > 1 && 12 * d + 16 * d + 4 * d + p.measureText(t) + 4 * d + s.measureText(subtitle) + 12 * d > most) t = t.dropLast(2) + "…"
            t
        }
        private val w: Int = if (iconOnly) (InlineAutofill.CHIP_HEIGHT_DP * d).toInt()
        else (12 * d + 16 * d + 4 * d + p.measureText(shownTitle) + 4 * d + s.measureText(subtitle) + 12 * d).toInt()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(w, (InlineAutofill.CHIP_HEIGHT_DP * d).toInt())

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            p.color = colours.fill
            canvas.drawRoundRect(0f, 0f, width.toFloat(), h, 16 * d, 16 * d, p)
            p.color = colours.text
            val cy = h / 2f
            if (iconOnly) {
                canvas.drawCircle(width / 2f, cy, 7 * d, p)
                return
            }
            canvas.drawCircle(12 * d + 8 * d, cy, 7 * d, p.apply { alpha = 120 })
            p.alpha = 255
            var x = 12 * d + 16 * d + 4 * d
            val fm = p.fontMetrics
            canvas.drawText(shownTitle, x, cy - (fm.ascent + fm.descent) / 2f, p)
            x += p.measureText(shownTitle) + 4 * d
            s.color = colours.hint
            val sm = s.fontMetrics
            canvas.drawText(subtitle, x, cy - (sm.ascent + sm.descent) / 2f, s)
        }
    }

    @Test
    fun picturesOfTheChipsOnTheBarInLightAndDark() {
        val out = System.getenv("KAON_SCREENSHOTS")?.let { File(it).apply { mkdirs() } } ?: return
        for ((name, mode) in listOf("light" to ThemeMode.LIGHT, "dark" to ThemeMode.DARK)) {
            prefs.themeMode = mode
            startService()
            field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            idle()
            val c = InlineAutofill.coloursOf(service.theme ?: if (mode == ThemeMode.DARK) KeyboardThemes.kaonDark() else KeyboardThemes.kaonLight())
            val chips = listOf(
                InlineAutofill.Chip(true) { it(MockChip(app, "", "", c, iconOnly = true)) },
                InlineAutofill.Chip(false) { it(MockChip(app, "asha@example.com", "Passwords", c)) },
                InlineAutofill.Chip(false) { it(MockChip(app, "asha.k@work.example", "Passwords", c)) },
            )
            service.autofill.show(chips)
            idle()
            for ((suffix, set) in listOf<Pair<String, () -> Unit>>("" to {}, "_with_paste_and_mic" to { strip.setClip("copied text"); strip.micShown = true })) {
                set()
                idle()
                layout()
                layout()
                val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bmp))
                File(out, "autofill_chips_$name$suffix.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
