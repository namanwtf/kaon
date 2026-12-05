package io.github.namanwtf.kaon.ime

import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.namanwtf.kaon.gesture.FlickPredictors
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gesture.GestureConfig
import io.github.namanwtf.kaon.gesture.KeyboardGestureInterpreter
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyboardListener
import io.github.namanwtf.kaon.keyboard.KeyboardSession
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.OneHandedMode
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.settings.KaonPrefs

/** Where the keyboard gets its [SuggestionProvider]: the real prediction engine unless a test or tool replaces [factory]. */
object SuggestionProviders {
    @Volatile
    var factory: (Context) -> SuggestionProvider = { KaonPrediction.suggestionProvider(it) }
}

/**
 * Kaon's input method. Owns the keyboard view and suggestion strip, reads the field's [EditorInfo], and wires key presses
 * into [InputLogic]. All typing behaviour lives in [InputLogic]; all drawing in [KeyboardView].
 */
class KaonInputMethodService : InputMethodService(), KeyboardListener, InputLogic.Listener {

    private lateinit var prefs: KaonPrefs
    private lateinit var repo: LayoutRepository
    private lateinit var session: KeyboardSession
    private lateinit var logic: InputLogic
    private lateinit var provider: SuggestionProvider
    private lateinit var swipe: SwipeTypingController
    private var gestures: KeyboardGestureInterpreter? = null

    private var container: LinearLayout? = null
    private var keyboardView: KeyboardView? = null
    private var strip: SuggestionStripView? = null

    private var profile: InputProfile = InputProfile.NONE
    private var theme: KeyboardTheme? = null

    private val prefListener = KaonPrefs.Listener { applySettings(animateTheme = true) }

    override fun onCreate() {
        super.onCreate()
        prefs = KaonPrefs.from(this)
        repo = LayoutRepository(AssetLayoutSource(assets))
        session = KeyboardSession(repo)
        session.setLanguage(prefs.currentLayout)
        provider = SuggestionProviders.factory(this)
        logic = InputLogic(provider, this)
        logic.flickPredictor = FlickPredictors.factory(this)
        val main = Handler(Looper.getMainLooper())
        swipe = SwipeTypingController(KaonPrediction.swipeWordSource(this), deliver = { main.post(it) })
        swipe.output = SwipeTypingController.Output { logic.onSwipeWords(it) }
        prefs.addListener(prefListener)
    }

    override fun onDestroy() {
        prefs.removeListener(prefListener)
        swipe.release()
        provider.release()
        logic.releaseFlickWords()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val kv = KeyboardView(this)
        kv.listener = this
        kv.gestureHost = ServiceGestureHost()
        kv.swipeHost = LetterKeyForwarder(swipe, provider) { logic.prepareFlickWords(it) }
        gestures = KeyboardGestureInterpreter(
            view = kv,
            swipeTypingLive = { swipe.isEnabled() },
            symbolsPage = { repo.resolve(session.languageId, LayerKind.SYMBOLS1, FieldVariant.TEXT, false) },
        ).also { kv.touchInterpreter = it }
        val sv = SuggestionStripView(this)
        sv.onCandidateClick = { logic.onCandidate(it) }
        kv.themeObserver = { t ->
            sv.setTheme(t)
            container?.setBackgroundColor(t.background)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // previews and popups of the top row rise into the strip
            clipChildren = false
            clipToPadding = false
            addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // From Android 15 (the keyboard window is edge to edge for apps targeting 35+) keep the keys clear of the navigation
        // bar, the rounded corners and any display cutout, on every side (landscape puts the bar at the side). Before that
        // the system already places the window above the navigation bar, so adding the inset again would pad twice.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, 0, bars.right, bars.bottom)
            } else {
                v.setPadding(0, 0, 0, 0)
            }
            insets
        }
        container = root
        keyboardView = kv
        strip = sv
        applySettings(animateTheme = false)
        refreshLayout()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        profile = InputProfile.from(info)
        session.startField(profile.layer, profile.variant, keepPage = restarting)
        applyLanguageToLogic()
        val ic = currentInputConnection
        logic.startInput(
            ic?.let { InputConnectionEditor(it, info?.inputType ?: 0, info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1) },
            profile,
        )
        keyboardView?.let {
            if (!restarting) it.resetShift()
            it.setEnterAction(profile.enter)
        }
        applySettings(animateTheme = false)
        refreshLayout()
        logic.refresh()
        updateStrip()
        swipe.invalidate()
        updateSwipe()
        swipe.warmUp()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardView?.cancelTouches()
        swipe.invalidate()
        logic.finishInput()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        // the keyboard is gone: stop the swipe thread and free the model and the lexicon, save what was learned and free the
        // dictionary
        keyboardView?.cancelTouches()
        swipe.release()
        provider.release()
        logic.releaseFlickWords()
        super.onWindowHidden()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        logic.onSelectionUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val id = newSubtype.getExtraValueOf(SUBTYPE_LAYOUT_KEY)
        if (id.isNotEmpty() && id != session.languageId) {
            setLanguage(id)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySettings(animateTheme = true)
    }

    // ---- settings ----

    private fun applySettings(animateTheme: Boolean) {
        val kv = keyboardView ?: return
        kv.keyPreviewEnabled = prefs.keyPreview && !profile.isPassword
        kv.longPressDelayMs = prefs.longPressDelayMs.toLong()
        kv.heightPercent = prefs.keyHeightPercent
        kv.oneHanded = when {
            !prefs.oneHanded -> OneHandedMode.OFF
            prefs.oneHandedRight -> OneHandedMode.RIGHT
            else -> OneHandedMode.LEFT
        }
        kv.feedback.refreshSystemSettings()
        kv.feedback.haptics = prefs.haptics
        kv.feedback.strength = prefs.vibrationStrength
        kv.feedback.sound = prefs.sound
        kv.feedback.volume = prefs.soundVolume

        val c = logic.config
        c.autoCapitalise = prefs.autoCapitalise
        c.autoCorrect = prefs.autoCorrect
        c.suggestions = prefs.suggestions
        c.doubleSpacePeriod = prefs.doubleSpacePeriod
        c.smartPunctuation = prefs.smartPunctuation
        c.incognitoForce = prefs.incognitoForce

        // gestures: the user's switches combined with what this field allows (no predicted words where nothing may be shown or learned)
        val gc = GestureConfig.from(prefs, profile)
        c.flickWords = gc.predictsWords
        kv.flickHintsVisible = gc.hints
        gestures?.config = gc

        val t = SystemPalette.resolve(this, prefs)
        if (t != theme) {
            theme = t
            kv.setTheme(t, animateTheme)
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) window?.window?.navigationBarColor = t.background
            container?.setBackgroundColor(t.background)
        }
        if (session.numberRow != prefs.numberRow) {
            session.numberRow = prefs.numberRow
            refreshLayout()
        }
        logic.refresh()
        updateStrip()
        updateSwipe()
    }

    /**
     * Swipe typing is on when the preference says so and the field is plain text: not a password, email, URL or number
     * field. Incognito fields still swipe; the typed words are simply not learned ([InputLogic] checks that).
     */
    private fun updateSwipe() {
        swipe.allowed = prefs.swipeTyping && profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT
        swipe.languageId = session.languageId
    }

    private fun refreshLayout() {
        val kv = keyboardView ?: return
        kv.setLayout(session.current())
        kv.spaceLabel = session.language().name
    }

    private fun updateStrip() {
        val sv = strip ?: return
        sv.incognito = logic.incognito
        val show = (prefs.suggestions && profile.composing) || (logic.incognito && profile.layer == LayerKind.LETTERS)
        sv.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun applyLanguageToLogic() {
        logic.languageId = session.languageId
        logic.locale = session.language().locale
        logic.rtl = session.language().rtl
    }

    private fun setLanguage(id: String) {
        session.setLanguage(id)
        prefs.currentLayout = session.languageId
        applyLanguageToLogic()
        val ic = currentInputConnection
        logic.startInput(ic?.let { InputConnectionEditor(it, currentInputEditorInfo?.inputType ?: 0) }, profile)
        keyboardView?.resetShift()
        refreshLayout()
        logic.refresh()
        swipe.invalidate()
        updateSwipe()
        swipe.warmUp()
    }

    // ---- KeyboardListener ----

    override fun onText(text: String, key: KeyDef, fromPopup: Boolean) = logic.onText(text)
    override fun onDelete(repeatCount: Int) = logic.onDelete(repeatCount)
    override fun onSpace() = logic.onSpace()
    override fun onEnter() = logic.onEnter()

    override fun onLayerSwitch(target: LayerKind) {
        session.switchLayer(target)
        refreshLayout()
    }

    override fun onLanguageSwitch() {
        val next = session.nextLanguage(prefs.enabledLayouts)
        if (next != null) setLanguage(next) else switchToNextKeyboard()
    }

    override fun onLanguagePicker() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
    }

    override fun onShiftChanged(state: ShiftState) {}

    override fun onOneHandedExit() {
        prefs.oneHanded = false
    }

    private fun switchToNextKeyboard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (!switchToNextInputMethod(false)) onLanguagePicker()
        } else {
            val token = window?.window?.attributes?.token
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            @Suppress("DEPRECATION")
            if (token == null || imm == null || !imm.switchToNextInputMethod(token, false)) onLanguagePicker()
        }
    }

    // ---- InputLogic.Listener ----

    override fun onSuggestions(candidates: List<Candidate>) {
        strip?.setCandidates(candidates)
    }

    override fun onAutoShift(shift: AutoShift) {
        keyboardView?.applyAutoShift(shift)
    }

    /** The view publishes its letter keys to one host; swipe typing, the suggestion provider and the flick words all need them. */
    private class LetterKeyForwarder(
        private val swipe: SwipeTypingHost,
        private val provider: SuggestionProvider,
        private val prepareFlick: (String) -> Unit,
    ) :
        SwipeTypingHost by swipe {
        override fun onLetterKeys(geometry: LetterKeyGeometry) {
            swipe.onLetterKeys(geometry)
            provider.onLetterKeys(geometry)
            prepareFlick(geometry.layoutId)
        }
    }

    override fun onFlickWords(words: List<FlickWord>) {
        keyboardView?.setFlickWords(words)
    }

    // ---- gestures: the interpreter has decided, this does it ----

    private inner class ServiceGestureHost : GestureHost {
        override fun onFlickWord(word: String) = logic.onFlickWord(word)

        override fun onFlickSymbol(text: String) = logic.onText(text)

        override fun onFlickLayer(target: LayerKind) = onLayerSwitch(target)

        override fun onDeleteWord() = logic.deleteWord()

        override fun onUndoWordDeletion() {
            logic.undoWordDeletion()
        }

        override fun onTrackpadMove(columns: Int, rows: Int) = logic.moveCursor(columns, rows)
    }

    companion object {
        /** Key in a subtype's extra value that names the layout, e.g. `KeyboardLayoutSet=de_qwertz`. */
        const val SUBTYPE_LAYOUT_KEY = "KeyboardLayoutSet"
    }
}
