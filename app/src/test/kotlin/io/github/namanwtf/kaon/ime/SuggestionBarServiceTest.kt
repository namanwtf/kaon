package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.os.Process
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.PopupActions
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol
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
import io.github.namanwtf.kaon.dictation.VoiceSetupLauncher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The suggestion bar and the bottom row in the real service: the mic at the end of the bar (and the emoji key in its old
 * place), the globe and the language name only with two or more languages, the comma's settings, and the copied-text chip;
 * each with the setting that brings 0.1.6 back, and through a fold or unfold.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SuggestionBarServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val signature = "aa11bb22"
    private lateinit var prefs: KaonPrefs
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private var ic: BaseInputConnection? = null

    private val keyboard get() = root.getChildAt(1) as KeyboardView
    private val strip get() = root.getChildAt(0) as SuggestionStripView
    private val panel get() = root.getChildAt(2) as EmojiPanelView

    private fun install(pkg: String) {
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(signature))
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        install(app.packageName)
        prefs = KaonPrefs.from(app)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun startService(inputType: Int = InputType.TYPE_CLASS_TEXT) {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        field(inputType)
    }

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1, imeOptions: Int = 0, restarting: Boolean = false) {
        attachInputConnection()
        service.onStartInputView(EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
            this.imeOptions = imeOptions
            packageName = "chat.app"
        }, restarting)
        idle()
    }

    private fun attachInputConnection() {
        val c = BaseInputConnection(root, true)
        ic = c
        var k: Class<*>? = service.javaClass
        while (k != null) {
            for (f in k.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, c)
                    return
                }
            }
            k = k.superclass
        }
        error("no mInputConnection field to set")
    }

    /** The window is rebuilt for a fold or unfold and the same field starts again. */
    private fun foldOrUnfold() {
        service.onConfigurationChanged(Configuration(app.resources.configuration))
        root = service.onCreateInputView() as ViewGroup
        field(restarting = false)
    }

    private val VOICE_SETUP: String = io.github.namanwtf.kaon.ui.VoiceSetupActivity::class.java.name

    private fun keys() = keyboard.currentLayout!!.keys
    private fun has(type: KeyType) = keys().any { it.type == type }
    private fun comma() = keys().first { it.type == KeyType.COMMA }

    // ---- the mic ----

    @Test
    fun withTheAddonTheMicIsOnTheBarAndTheEmojiKeyWhereTheMicKeyWas() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        assertTrue(prefs.stripMic, "on by default")
        assertTrue(strip.micShown)
        assertEquals(View.VISIBLE, strip.visibility)
        assertFalse(has(KeyType.MIC))
        assertTrue(has(KeyType.EMOJI))
    }

    @Test
    fun switchingBothSettingsOffBringsTheOldRowBackExactly() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        prefs.stripMic = false
        prefs.emojiKey = false
        idle()
        assertFalse(strip.micShown)
        assertTrue(has(KeyType.MIC))
        assertFalse(has(KeyType.EMOJI))
        val old = keyboard.currentLayout!!.rows.last().keys.map { it.type to it.weight }
        prefs.stripMic = true
        idle()
        prefs.stripMic = false
        idle()
        assertEquals(old, keyboard.currentLayout!!.rows.last().keys.map { it.type to it.weight })
    }

    @Test
    fun theEmojiKeyIsItsOwnSettingAndTheMicSettingOnlyMovesTheMic() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        assertTrue(prefs.emojiKey, "on by default")
        prefs.stripMic = false
        idle()
        assertTrue(has(KeyType.MIC) && has(KeyType.EMOJI), "the mic back on the row, the emoji key stays")
        assertFalse(strip.micShown)
        prefs.emojiKey = false
        idle()
        assertTrue(has(KeyType.MIC))
        assertFalse(has(KeyType.EMOJI))
        prefs.stripMic = true
        idle()
        assertTrue(strip.micShown)
        assertFalse(has(KeyType.MIC) || has(KeyType.EMOJI), "the mic on the bar, no emoji key")
        prefs.emojiKey = true
        idle()
        assertTrue(has(KeyType.EMOJI))
        assertFalse(has(KeyType.MIC))
    }

    @Test
    fun withoutTheAddonTheEmojiKeySettingStillWorks() {
        prefs.emojiKey = false
        startService()
        assertFalse(has(KeyType.EMOJI))
        assertFalse(has(KeyType.MIC))
        prefs.emojiKey = true
        idle()
        assertTrue(has(KeyType.EMOJI))
    }

    @Test
    fun withoutTheAddonTheMicIsOnTheBarAndItsFirstTapOpensTheVoiceSetup() {
        // changed on purpose: voice typing is built in now, so a fresh install offers the mic without the add-on (it used to
        // show no mic then); with no speech model yet, its first tap goes through the dictation controller to the setup
        startService()
        assertTrue(strip.micShown, "no add-on: the mic is on the bar")
        assertFalse(has(KeyType.MIC), "and not on the row as well")
        assertTrue(has(KeyType.EMOJI))
        strip.onMic!!.invoke()
        idle()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(VOICE_SETUP, started?.component?.className, "the first tap opens the voice setup")
        assertEquals("NEED_MODEL", started?.getStringExtra(VoiceSetupLauncher.EXTRA_REASON))
        assertEquals("Set up", strip.voice?.actionLabel, "the bar says what is missing, with its button")
        assertFalse(strip.micActive, "nothing is recording")
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "nothing bound")
    }

    @Test
    fun theVoiceSwitchOffTakesTheMicAwayEverywhere() {
        prefs.voiceKey = false
        startService()
        assertFalse(strip.micShown)
        assertFalse(has(KeyType.MIC))
        prefs.stripMic = false
        idle()
        assertFalse(strip.micShown)
        assertFalse(has(KeyType.MIC))
        assertTrue(has(KeyType.EMOJI))
    }

    @Test
    fun noMicOnTheBarInPasswordEmailUrlAndNumberFields() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        for ((name, type) in mapOf(
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "url" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "number" to InputType.TYPE_CLASS_NUMBER,
        )) {
            field(type, fieldId = type)
            assertFalse(strip.micShown, name)
        }
        field(InputType.TYPE_CLASS_TEXT, fieldId = 99)
        assertTrue(strip.micShown, "back in a plain field")
    }

    @Test
    fun theMicOnTheBarStartsTheDictationAndShowsWhileItRuns() {
        // the add-on is used while the speech model is missing only when the user chose it ("Use the Kaon Voice app for now")
        prefs.voiceUseAddon = true
        install(VoiceProtocol.ADDON_PACKAGE)
        val received = ArrayList<Int>()
        val binder = Messenger(Handler(Looper.getMainLooper()) { msg -> received += msg.what; true }).binder
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.SERVICE_CLASS), binder)
        startService()
        strip.onMic!!.invoke()
        idle()
        assertTrue(VoiceProtocol.MSG_START in received)
        assertTrue(strip.micActive)
        assertTrue(strip.voice != null, "the voice status shows on the bar")
    }

    @Test
    fun theMicStaysThroughAFoldOrUnfold() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        foldOrUnfold()
        assertTrue(strip.micShown)
        assertTrue(has(KeyType.EMOJI))
    }

    // ---- the emoji key ----

    @Test
    fun theEmojiKeyOpensAndClosesThePanel() {
        startService()
        keyboard.listener!!.onEmojiKey()
        idle()
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, keyboard.visibility)
        keyboard.listener!!.onEmojiKey()
        idle()
        assertEquals(View.GONE, panel.visibility)
    }

    // ---- the globe and the space bar ----

    @Test
    fun oneLanguageHasNoGlobeAndAPlainSpaceBar() {
        prefs.enabledLayouts = listOf("en_qwerty")
        startService()
        assertFalse(has(KeyType.LANGUAGE_SWITCH))
        assertEquals("", keyboard.spaceLabel)
        keyboard.listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
        idle()
        assertFalse(has(KeyType.LANGUAGE_SWITCH), "nor on the symbols page")
    }

    @Test
    fun twoLanguagesHaveTheGlobeAndTheName() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        startService()
        assertTrue(has(KeyType.LANGUAGE_SWITCH))
        assertEquals("English", keyboard.spaceLabel)
        prefs.spaceBarFullName = true
        idle()
        assertEquals("English (QWERTY)", keyboard.spaceLabel, "the full name still works")
        prefs.enabledLayouts = listOf("de_qwertz")
        idle()
        assertFalse(has(KeyType.LANGUAGE_SWITCH), "a language removed in the settings takes the globe with it")
        assertEquals("", keyboard.spaceLabel)
    }

    @Test
    fun theSettingKeepsTheGlobeAndTheNameWithOneLanguage() {
        prefs.enabledLayouts = listOf("en_qwerty")
        prefs.oneLanguageGlobe = true
        startService()
        assertTrue(has(KeyType.LANGUAGE_SWITCH))
        assertEquals("English", keyboard.spaceLabel)
    }

    @Test
    fun withOneLanguageTheFullNameShowsOnlyWithTheOneLayoutGlobe() {
        // the owner asked for no name with one language: the full-name switch alone changes nothing (the settings grey it out)
        prefs.enabledLayouts = listOf("en_qwerty")
        prefs.spaceBarFullName = true
        startService()
        assertEquals("", keyboard.spaceLabel)
        // with "Globe key and language name with one layout" on, the full-name switch works again
        prefs.oneLanguageGlobe = true
        idle()
        assertEquals("English (QWERTY)", keyboard.spaceLabel)
        prefs.spaceBarFullName = false
        idle()
        assertEquals("English", keyboard.spaceLabel)
    }

    @Test
    fun withOneLanguageTheSymbolsPagesOfferTheOtherKeyboardsOnTheComma() {
        // the globe left the symbols pages too: holding their comma offers the system's keyboard picker, as on the letters
        prefs.enabledLayouts = listOf("en_qwerty")
        prefs.commaSettings = false // even with the comma's settings off: it is the only way to other keyboards there
        startService()
        for (page in listOf(LayerKind.SYMBOLS1, LayerKind.SYMBOLS2)) {
            keyboard.listener!!.onLayerSwitch(page)
            idle()
            assertFalse(has(KeyType.LANGUAGE_SWITCH), "$page")
            assertEquals(listOf(",", PopupActions.KEYBOARDS), comma().popups, "$page: the comma first, then the keyboards")
        }
        // the number and phone pads never had a globe (nor in 0.1.6): they stay as they were
        for (type in listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE)) {
            field(type, fieldId = type + 10)
            idle()
            assertTrue(keys().none { k -> k.popups.any { PopupActions.isAction(it) } }, "pad $type: no action")
        }
        // the globe is back (two layouts, or the one-layout switch): the symbols comma is as in 0.1.6
        for (setUp in listOf<() -> Unit>({ prefs.oneLanguageGlobe = true }, { prefs.oneLanguageGlobe = false; prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz") })) {
            setUp()
            field(fieldId = 99)
            idle()
            keyboard.listener!!.onLayerSwitch(LayerKind.SYMBOLS1)
            idle()
            assertTrue(has(KeyType.LANGUAGE_SWITCH))
            assertTrue(comma().popups.isEmpty(), "the symbols comma has no popup, as in 0.1.6")
        }
    }

    @Test
    fun theGlobeFollowsTheLanguagesThroughAFold() {
        prefs.enabledLayouts = listOf("en_qwerty")
        startService()
        foldOrUnfold()
        assertFalse(has(KeyType.LANGUAGE_SWITCH))
        prefs.enabledLayouts = listOf("en_qwerty", "fr_azerty")
        idle()
        foldOrUnfold()
        assertTrue(has(KeyType.LANGUAGE_SWITCH))
    }

    // ---- the comma ----

    @Test
    fun theCommaOffersTheSettingsAndWhatHasNoKey() {
        prefs.enabledLayouts = listOf("en_qwerty")
        startService()
        assertEquals(listOf(PopupActions.SETTINGS, PopupActions.KEYBOARDS), comma().popups.filter { PopupActions.isAction(it) }, "no globe: the keyboard picker is here")
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        idle()
        assertEquals(listOf(PopupActions.SETTINGS), comma().popups.filter { PopupActions.isAction(it) })
        assertEquals(",", comma().popups.first(), "the comma first: holding and letting go types it")
        prefs.stripMic = false
        idle()
        assertEquals(listOf(PopupActions.SETTINGS), comma().popups.filter { PopupActions.isAction(it) }, "the emoji key is still there")
        prefs.emojiKey = false
        idle()
        assertEquals(listOf(PopupActions.SETTINGS, PopupActions.EMOJI), comma().popups.filter { PopupActions.isAction(it) }, "no emoji key: emoji is here")
        prefs.commaSettings = false
        idle()
        assertTrue(comma().popups.none { PopupActions.isAction(it) }, "off: the comma as before")
    }

    @Test
    fun withTheGlobeHiddenTheCommaAlwaysOffersTheKeyboards() {
        prefs.enabledLayouts = listOf("en_qwerty")
        prefs.commaSettings = false
        startService()
        assertFalse(has(KeyType.LANGUAGE_SWITCH))
        assertEquals(listOf(PopupActions.KEYBOARDS), comma().popups.filter { PopupActions.isAction(it) }, "the only way to other keyboards")
        assertEquals(",", comma().popups.first())
        prefs.oneLanguageGlobe = true
        idle()
        assertTrue(has(KeyType.LANGUAGE_SWITCH))
        assertTrue(comma().popups.none { PopupActions.isAction(it) }, "the globe is back: the comma as in 0.1.6")
        prefs.oneLanguageGlobe = false
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        idle()
        assertTrue(comma().popups.none { PopupActions.isAction(it) })
    }

    @Test
    fun theFourSwitchesTogetherGiveBackTheBottomRowAndTheCommaOf016() {
        // the add-on installed: 0.1.6 put its mic key on the row too, so both versions offer the mic here
        install(VoiceProtocol.ADDON_PACKAGE)
        prefs.enabledLayouts = listOf("en_qwerty")
        prefs.emojiKey = false
        prefs.stripMic = false
        prefs.oneLanguageGlobe = true
        prefs.commaSettings = false
        startService()
        // 0.1.6 built the letters page as the layout file plus the mic key, nothing else (its resolve had no other step)
        val repo016 = io.github.namanwtf.kaon.keyboard.LayoutRepository(io.github.namanwtf.kaon.keyboard.AssetLayoutSource(app.assets))
        // everything a key is (KeyDef compares by identity)
        fun bottom(l: io.github.namanwtf.kaon.keyboard.KeyboardLayout) = l.rows.last().keys.map {
            listOf(it.type, it.label, it.text, it.shiftedLabel, it.shiftedText, it.popups, it.shiftedPopups, it.weight, it.target, it.hint)
        }
        val letters016 = repo016.resolve("en_qwerty", LayerKind.LETTERS, io.github.namanwtf.kaon.keyboard.FieldVariant.TEXT, false, voiceKey = true)
        assertEquals(
            listOf(KeyType.LAYER_SWITCH, KeyType.LANGUAGE_SWITCH, KeyType.MIC, KeyType.COMMA, KeyType.SPACE, KeyType.PERIOD, KeyType.ENTER),
            bottom(letters016).map { it[0] },
            "the 0.1.6 row: symbols, globe, mic, comma, space, period, enter",
        )
        assertEquals(bottom(letters016), bottom(keyboard.currentLayout!!), "every key of the row as in 0.1.6, widths and popups included")
        assertTrue(comma().popups.isEmpty() && comma().shiftedPopups.isEmpty(), "no popup on the comma: holding it is hold-to-move, as in 0.1.6")
        assertFalse(strip.micShown, "the mic only on the row")
        assertEquals("English", keyboard.spaceLabel, "the language on the space bar, as in 0.1.6")
        // the symbols pages too
        for (page in listOf(LayerKind.SYMBOLS1, LayerKind.SYMBOLS2)) {
            keyboard.listener!!.onLayerSwitch(page)
            idle()
            val page016 = repo016.resolve("en_qwerty", page, io.github.namanwtf.kaon.keyboard.FieldVariant.TEXT, false)
            assertEquals(bottom(page016), bottom(keyboard.currentLayout!!), "$page as in 0.1.6")
        }
    }

    @Test
    fun theCommaActionsDoWhatTheySay() {
        startService()
        keyboard.listener!!.onPopupAction(PopupActions.EMOJI)
        idle()
        assertEquals(View.VISIBLE, panel.visibility)
        keyboard.listener!!.onPopupAction(PopupActions.EMOJI)
        idle()
        assertEquals(View.GONE, panel.visibility)
        // the launcher's entry for this app, as the real package manager would answer it
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        val info = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply { packageName = app.packageName; name = "io.github.namanwtf.kaon.ui.SettingsActivity" }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(launcher, info)
        keyboard.listener!!.onPopupAction(PopupActions.SETTINGS)
        val started = shadowOf(app).nextStartedActivity
        assertTrue(started != null && started.component?.className?.endsWith(".ui.SettingsActivity") == true, "the settings open: $started")
        keyboard.listener!!.onPopupAction(PopupActions.KEYBOARDS) // the system's picker: nothing to see on a simulated phone, and no crash
    }

    // ---- the copied-text chip ----

    private val clipboard get() = app.getSystemService(ClipboardManager::class.java)

    private var copies = 0

    private fun copy(text: String, agoMs: Long = 5_000, sensitive: Boolean = false) {
        val clip = ClipData.newPlainText("t", text)
        if (sensitive) clip.description.extras = android.os.PersistableBundle().apply { putBoolean(ClipboardChip.EXTRA_IS_SENSITIVE, true) }
        clipboard.setPrimaryClip(clip)
        // the system stamps a clip when it is copied (so does the simulation, with its own clock): stamp it as the keyboard will see it.
        // Each copy of a test gets its own millisecond, as two real copies do (the keyboard tells clips apart by their stamp)
        copies++
        ClipDescription::class.java.getMethod("setTimestamp", Long::class.javaPrimitiveType).invoke(clipboard.primaryClipDescription, System.currentTimeMillis() - agoMs + copies)
    }

    @Test
    fun recentlyCopiedTextIsOfferedAndPastedOnATap() {
        copy("See you at five")
        startService()
        assertEquals("See you at five", strip.clipLabel)
        strip.onClipChip!!.invoke()
        idle()
        assertEquals("See you at five", ic!!.getTextBeforeCursor(100, 0).toString())
        assertNull(strip.clipLabel, "gone once used")
    }

    @Test
    fun typingDismissingHidingOrTheEndOfTheMinuteTakeTheChipAway() {
        copy("one")
        startService()
        assertEquals("one", strip.clipLabel)
        keyboard.listener!!.onText("a", keys().first { it.type == KeyType.LETTER }, false)
        assertNull(strip.clipLabel, "typing")

        copy("two")
        field(fieldId = 2)
        assertEquals("two", strip.clipLabel)
        strip.onClipDismiss!!.invoke()
        assertNull(strip.clipLabel, "dismissed")

        copy("three")
        field(fieldId = 3)
        assertEquals("three", strip.clipLabel)
        service.onWindowHidden()
        assertNull(strip.clipLabel, "hidden")

        copy("four", agoMs = 50_000)
        field(fieldId = 4)
        assertEquals("four", strip.clipLabel)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertNull(strip.clipLabel, "the minute is over")
    }

    @Test
    fun oldTextAndTheSettingOffOfferNothing() {
        copy("old", agoMs = 61_000)
        startService()
        assertNull(strip.clipLabel)
        prefs.clipboardSuggest = false
        copy("new")
        field(fieldId = 2)
        assertNull(strip.clipLabel)
    }

    @Test
    fun neverInPasswordIncognitoOrNoSuggestionFields() {
        copy("hello there")
        startService(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertNull(strip.clipLabel, "password")
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, fieldId = 2)
        assertNull(strip.clipLabel, "no suggestions")
        field(InputType.TYPE_CLASS_TEXT, fieldId = 3, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertNull(strip.clipLabel, "incognito")
        prefs.incognitoForce = true
        idle()
        field(InputType.TYPE_CLASS_TEXT, fieldId = 4)
        assertNull(strip.clipLabel, "incognito everywhere")
        prefs.incognitoForce = false
        idle()
        field(InputType.TYPE_CLASS_TEXT, fieldId = 5)
        assertEquals("hello there", strip.clipLabel, "and a plain field offers it")
    }

    @Test
    fun privateLookingTextIsOfferedWithoutAPreview() {
        copy("482913")
        startService()
        assertEquals("Paste", strip.clipLabel)
        copy("my note", sensitive = true)
        field(fieldId = 2)
        assertEquals("Paste", strip.clipLabel)
        strip.onClipChip!!.invoke()
        assertEquals("my note", ic!!.getTextBeforeCursor(100, 0).toString(), "a tap still pastes it")
    }

    @Test
    fun aClipPastedOrDismissedIsNeverOfferedAgain() {
        copy("one")
        startService()
        strip.onClipChip!!.invoke()
        idle()
        field(fieldId = 2)
        assertNull(strip.clipLabel, "pasted: not in another field")
        field(fieldId = 1)
        assertNull(strip.clipLabel, "nor back in the first")

        copy("two")
        field(fieldId = 3)
        assertEquals("two", strip.clipLabel, "a new clip is offered")
        strip.onClipDismiss!!.invoke()
        field(fieldId = 4)
        assertNull(strip.clipLabel, "dismissed: not in another field")
        service.onWindowHidden()
        field(fieldId = 3)
        assertNull(strip.clipLabel, "nor where it was dismissed")
    }

    @Test
    fun aClipIsOfferedOnceInEachField() {
        copy("hello there")
        startService()
        assertEquals("hello there", strip.clipLabel)
        keyboard.listener!!.onText("a", keys().first { it.type == KeyType.LETTER }, false)
        assertNull(strip.clipLabel, "typing")
        service.onWindowHidden()
        field(fieldId = 1)
        assertNull(strip.clipLabel, "the same field again: already offered there")
        field(fieldId = 2)
        assertEquals("hello there", strip.clipLabel, "another field: offered")
        field(fieldId = 1)
        assertNull(strip.clipLabel, "and the first field still remembers it")
    }

    @Test
    fun webAndEmailAddressFieldsOfferTheChip() {
        copy("hello there")
        startService(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        assertEquals("hello there", strip.clipLabel, "web address")
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, fieldId = 2)
        assertEquals("hello there", strip.clipLabel, "email address")
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, fieldId = 3)
        assertNull(strip.clipLabel, "a web password field")
        field(InputType.TYPE_CLASS_NUMBER, fieldId = 4)
        assertNull(strip.clipLabel, "the number pad")
    }

    @Test
    fun aRestartThatTurnsTheFieldIntoAPasswordOrIncognitoFieldTakesTheChipAway() {
        copy("hello there")
        startService()
        assertEquals("hello there", strip.clipLabel)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, fieldId = 1, restarting = true)
        assertNull(strip.clipLabel, "now a password field")

        copy("again")
        field(fieldId = 2)
        assertEquals("again", strip.clipLabel)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 2, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, restarting = true)
        assertNull(strip.clipLabel, "now incognito")

        copy("third")
        field(fieldId = 3)
        assertEquals("third", strip.clipLabel)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, fieldId = 3, restarting = true)
        assertEquals("third", strip.clipLabel, "a restart that changes nothing that matters keeps it")
    }

    @Test
    fun theChipCanBeDismissedWithAScreenReader() {
        copy("hello there")
        startService()
        val delegate = androidx.core.view.ViewCompat.getAccessibilityDelegate(strip)!!
        val provider = delegate.getAccessibilityNodeProvider(strip)!!
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val ids = ArrayList<Int>()
        delegate.javaClass.getDeclaredMethod("getVisibleVirtualViews", MutableList::class.java).apply { isAccessible = true }.invoke(delegate, ids)
        val chip = ids.first { id -> provider.createAccessibilityNodeInfo(id)?.actionList?.any { it.id == SuggestionStripView.ACTION_DISMISS_CLIP } == true }
        val action = provider.createAccessibilityNodeInfo(chip)!!.actionList.first { it.id == SuggestionStripView.ACTION_DISMISS_CLIP }
        assertEquals("Dismiss", action.label.toString())
        assertTrue(provider.performAction(chip, SuggestionStripView.ACTION_DISMISS_CLIP, null))
        assertNull(strip.clipLabel)
        field(fieldId = 2)
        assertNull(strip.clipLabel, "dismissed for good")
    }

    @Test
    fun theChipSurvivesAFoldOrUnfold() {
        copy("keep me")
        startService()
        foldOrUnfold()
        assertEquals("keep me", strip.clipLabel)
    }
}
