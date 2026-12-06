package io.github.namanwtf.kaon.ime

import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.namanwtf.kaon.dictation.DictationAction
import io.github.namanwtf.kaon.dictation.DictationController
import io.github.namanwtf.kaon.dictation.DictationHost
import io.github.namanwtf.kaon.dictation.DictationPhase
import io.github.namanwtf.kaon.dictation.DictationProblem
import io.github.namanwtf.kaon.dictation.DictationTimer
import io.github.namanwtf.kaon.dictation.DictationUi
import io.github.namanwtf.kaon.dictation.VoiceClientEngine
import io.github.namanwtf.kaon.dictation.dictationLanguage
import io.github.namanwtf.kaon.gesture.FlickPredictors
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gesture.GestureConfig
import io.github.namanwtf.kaon.gesture.KeyboardGestureInterpreter
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
import io.github.namanwtf.kaon.keyboard.BigScreenWidth
import io.github.namanwtf.kaon.keyboard.SpaceBarText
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
import io.github.namanwtf.kaon.keyboard.VoiceStripStatus
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.voiceclient.VoiceClient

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
    private lateinit var voice: VoiceClient
    private lateinit var dictation: DictationController
    private lateinit var mainHandler: Handler

    private var container: BigScreenFrame? = null
    private var keyboardView: KeyboardView? = null
    private var strip: SuggestionStripView? = null

    private var profile: InputProfile = InputProfile.NONE
    private var theme: KeyboardTheme? = null

    // Several preferences can change in one go ("reset all" removes every key, one notification each): apply them once.
    private val applyRunnable = Runnable { applySettings(animateTheme = true) }

    private val prefListener = KaonPrefs.Listener { key ->
        // the settings app (the languages screen, "reset all") changed the current language: the open keyboard follows
        if ((key == null || key == KaonPrefs.Keys.CURRENT_LAYOUT) && prefs.currentLayout != session.languageId) followStoredLanguage()
        mainHandler.removeCallbacks(applyRunnable)
        mainHandler.post(applyRunnable)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = KaonPrefs.from(this)
        repo = LayoutRepository(AssetLayoutSource(assets))
        session = KeyboardSession(repo)
        session.setLanguage(prefs.currentLayout)
        provider = SafeSuggestionProvider(SuggestionProviders.factory(this))
        logic = InputLogic(provider, this)
        logic.flickPredictor = SafeFlickPredictor(FlickPredictors.factory(this))
        val main = Handler(Looper.getMainLooper())
        mainHandler = main
        // the dictionary and the learned words are read on a background thread: when they are in, ask for suggestions again
        val askAgain = Runnable { main.post { if (inputViewStarted) logic.refresh() } }
        (provider as? ReadyNotifier)?.setReadyListener(askAgain)
        (logic.flickPredictor as? ReadyNotifier)?.setReadyListener(askAgain)
        val timer = HandlerTimer(main)
        swipe = SwipeTypingController(
            KaonPrediction.swipeWordSource(this), deliver = { main.post(it) }, timer = timer, guard = NeuralGuards.get(this),
        )
        swipe.output = SwipeTypingController.Output { logic.onSwipeWords(it) }
        voice = VoiceClient(this)
        dictation = DictationController(VoiceClientEngine(voice), ServiceDictationHost(), timer)
        prefs.addListener(prefListener)
    }

    override fun onDestroy() {
        prefs.removeListener(prefListener)
        mainHandler.removeCallbacks(applyRunnable)
        dictation.release()
        swipe.release()
        provider.release()
        logic.releaseFlickWords()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        // The system calls this again after a rotation, fold or unfold, and the new views start in their built-in default
        // look: whatever theme this service applied to the previous views must be applied to these as well.
        theme = null
        // the shift or caps lock the user set on the old view is put on the new one when the same field starts again
        if (configRestartPending) keyboardView?.shiftState?.takeIf { it != ShiftState.OFF }?.let { carriedShift = it }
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
        sv.onCandidateClick = { dictation.onUserTyped(); logic.onCandidate(it) }
        sv.onCandidateLongClick = { i ->
            // hold a suggestion to forget a word the keyboard learned
            val forgotten = logic.onCandidateLongPress(i)
            if (forgotten != null) android.widget.Toast.makeText(this, getString(R.string.suggestion_forgotten, forgotten), android.widget.Toast.LENGTH_SHORT).show()
            forgotten != null
        }
        sv.onVoiceAction = ::onVoiceAction
        kv.themeObserver = { t ->
            sv.setTheme(t)
            container?.setBackgroundColor(t.background)
        }

        // on a big screen (an unfolded foldable, a tablet) this column keeps the strip and the keys at a comfortable width
        val root = BigScreenFrame(this).apply {
            orientation = LinearLayout.VERTICAL
            keyboard = kv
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
        kv.setEnterAction(profile.enter)
        refreshLayout()
        // a dictation that is running or has failed is shown on the new mic key and strip as well
        renderDictation(dictation.ui)
        return root
    }

    /** Kind, id and app of the field the input view was last started for (a dictation belongs to it). */
    private var lastField: Triple<Int, Int, String?>? = null

    /** The system rebuilt the keyboard window for a configuration change and will start the input view again. */
    private var configRestartPending = false

    /** Shift or caps lock of the view that a configuration change replaced, for the new view. */
    private var carriedShift: ShiftState? = null

    /** An input view was started and has not been finished or hidden since. */
    private var inputViewStarted = false

    /**
     * The EditorInfo of the last [onStartInputView]. The system gives the same instance again when the keyboard is shown
     * again in the same field or the window is reconfigured (fold, rotation); its initial selection is then old.
     */
    private var lastEditorInfo: EditorInfo? = null

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val freshInfo = info == null || info !== lastEditorInfo
        lastEditorInfo = info
        profile = InputProfile.from(info)
        addonInstalled = null
        // A rotation, fold or unfold makes the system rebuild the keyboard window and start the input view again with
        // restarting = false, although nothing about the field changed: that is a restart, not a new field.
        val field = Triple(info?.inputType ?: 0, info?.fieldId ?: 0, info?.packageName)
        val restart = restarting || (configRestartPending && field == lastField)
        configRestartPending = false
        inputViewStarted = true
        session.startField(profile.layer, profile.variant, keepPage = restart)
        applyLanguageToLogic()
        val ic = currentInputConnection
        logic.startInput(
            ic?.let {
                InputConnectionEditor.forField(it, info?.inputType ?: 0, info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1, freshInfo)
            },
            profile,
        )
        // a new field is a new place to write: a dictation of the old one must not land here. A restart in the same field
        // (the app re-reading its state) keeps it; a restart that changed the field's kind or id is a different field.
        if (!restart || field != lastField) dictation.cancel()
        lastField = field
        val shiftToKeep = carriedShift
        carriedShift = null
        keyboardView?.let {
            if (!restart) it.resetShift() else if (shiftToKeep != null) it.restoreShift(shiftToKeep)
            it.setEnterAction(profile.enter)
        }
        applySettings(animateTheme = false) // ends in logic.refresh()
        refreshLayout()
        updateStrip()
        swipe.invalidate()
        updateSwipe()
        swipe.warmUp()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        configRestartPending = false
        carriedShift = null
        inputViewStarted = false
        if (finishingInput) dictation.cancel()
        keyboardView?.cancelTouches()
        swipe.invalidate()
        logic.finishInput()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        configRestartPending = false
        carriedShift = null
        inputViewStarted = false
        // the keyboard is gone: the swipe model and lexicon are freed after a short grace period (one timer, no polling), what
        // was learned is saved and the dictionary freed
        keyboardView?.cancelTouches()
        dictation.cancel() // never record while the keyboard is not on screen
        swipe.hide()
        // what was learned is saved; the dictionary and the learned words stay in memory (showing the keyboard again would
        // otherwise read them again) until the system says it needs the memory, see onTrimMemory
        provider.onHidden()
        super.onWindowHidden()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // not while the keyboard is on screen: dropping them then would only make the next key wait for a reload
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !inputViewStarted) {
            provider.release()
            logic.releaseFlickWords()
        }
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
        if (id.isEmpty() || id == session.languageId) return
        // the system answering an earlier request of ours (see [announceLanguage]) with a language we have already left
        if (SystemClock.uptimeMillis() - announcedAt < ANNOUNCE_WINDOW_MS) return
        setLanguage(id, announce = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // only a keyboard that is on screen is started again by the system; a hidden one is simply shown later as a new field
        configRestartPending = inputViewStarted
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
        container?.let {
            it.widthMode = BigScreenWidth.fromId(prefs.bigScreenWidth)
            it.oneHanded = kv.oneHanded
        }
        swallow { kv.feedback.refreshSystemSettings() }
        kv.feedback.haptics = prefs.haptics
        kv.feedback.strength = prefs.vibrationStrength
        kv.feedback.sound = prefs.sound
        kv.feedback.volume = prefs.soundVolume

        val c = logic.config
        val flickWasWanted = c.flickWords && c.suggestions
        c.autoCapitalise = prefs.autoCapitalise
        c.autoCorrect = prefs.autoCorrect
        c.suggestions = prefs.suggestions
        c.doubleSpacePeriod = prefs.doubleSpacePeriod
        c.smartPunctuation = prefs.smartPunctuation
        c.incognitoForce = prefs.incognitoForce

        // gestures: the user's switches combined with what this field allows (no predicted words where nothing may be shown or learned)
        val gc = GestureConfig.from(prefs, profile, canSwitchLanguage = session.canSwitchLanguage(prefs.enabledLayouts))
        c.flickWords = gc.predictsWords
        // switched on while a field is open: the hints need the engine, which is otherwise only prepared when a field starts
        if (inputViewStarted && !flickWasWanted && c.flickWords && c.suggestions) logic.prepareFlickWords(session.languageId)
        kv.flickHintsVisible = gc.hints
        gestures?.config = gc
        applySpaceBar(kv, gc.spaceSwipe)

        val t = SystemPalette.resolve(this, prefs)
        if (t != theme) {
            theme = t
            kv.setTheme(t, animateTheme)
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) window?.window?.navigationBarColor = t.background
            container?.setBackgroundColor(t.background)
            applyNavigationBarAppearance(t)
        }
        if (session.numberRow != prefs.numberRow) {
            session.numberRow = prefs.numberRow
            refreshLayout()
        }
        updateVoiceKey()
        logic.refresh()
        updateStrip()
        updateSwipe()
    }

    /**
     * Dark or light icons on the navigation bar under the keyboard, to match the keyboard's own colours rather than the
     * system's day/night setting (the icons would otherwise be unreadable on Kaon Light in a dark system, or the reverse).
     */
    private fun applyNavigationBarAppearance(t: KeyboardTheme) {
        swallow {
            val w = window?.window ?: return@swallow
            WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = !t.isDark
        }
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
        applySpaceBar(kv, GestureConfig.from(prefs, profile, session.canSwitchLanguage(prefs.enabledLayouts)).spaceSwipe)
    }

    /** The language's own name on the space bar, the layout only when two enabled layouts share a language, thin chevrons when swiping changes the language. */
    private fun applySpaceBar(kv: KeyboardView, chevrons: Boolean) {
        val current = session.language()
        if (prefs.spaceBarFullName) {
            // the older look: the layout's whole name ("English (QWERTY)")
            kv.setSpaceBar(current.name, "", current.name, chevrons)
            return
        }
        val enabled = prefs.enabledLayouts.mapNotNull { repo.getOrNull(it) }.filter { it.isLetterPage }
        val text = SpaceBarText.of(current, enabled)
        val description = if (text.layoutName.isEmpty()) text.language else getString(R.string.key_layout_description, text.language, text.layoutName)
        kv.setSpaceBar(text.language, text.variant, description, chevrons)
    }

    private fun updateStrip() {
        val sv = strip ?: return
        sv.incognito = logic.incognito
        val show = (prefs.suggestions && profile.composing) || (logic.incognito && profile.layer == LayerKind.LETTERS) ||
            dictation.ui.phase != DictationPhase.IDLE
        // INVISIBLE, not GONE: the keyboard keeps one height from field to field (an address bar, a password field and a text
        // box would otherwise differ by a strip and make the app behind it re-layout), and a preview over a top-row key
        // has the strip's space to rise into
        sv.visibility = if (show) View.VISIBLE else View.INVISIBLE
    }

    private fun applyLanguageToLogic() {
        logic.languageId = session.languageId
        logic.locale = session.language().locale
        logic.rtl = session.language().rtl
    }

    /**
     * The language changed inside the app (globe key, settings screen, reset). [announce] tells the system which subtype is
     * now in use, so that its keyboard switcher, the picker and what it re-announces after another keyboard was used all
     * agree with what the user sees; false when the system itself just told us (the long-press picker).
     */
    private fun setLanguage(id: String, announce: Boolean = true) {
        session.setLanguage(id)
        prefs.currentLayout = session.languageId
        if (announce) announceLanguage(session.languageId)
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

    /** The language the settings app stored is not the one on the keyboard (any more): switch to it. */
    private fun followStoredLanguage() {
        val id = prefs.currentLayout
        if (inputViewStarted) {
            setLanguage(id)
            return
        }
        // no field is being edited: only the state changes, nothing is read from or written to an editor
        session.setLanguage(id)
        if (prefs.currentLayout != session.languageId) prefs.currentLayout = session.languageId
        announceLanguage(session.languageId) // so that a stale system subtype cannot switch the language back later
        applyLanguageToLogic()
        refreshLayout()
        updateSwipe()
    }

    /**
     * Tells the system that this keyboard's current subtype is the one of [layoutId] (API 28+, through the keyboard's own
     * subtype list; any failure is ignored, the keyboard then simply works as before). The system answers with
     * [onCurrentInputMethodSubtypeChanged]; answers arriving shortly after are not taken for a choice of the user.
     */
    private fun announceLanguage(layoutId: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        announcedAt = SystemClock.uptimeMillis()
        swallow {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@swallow
            val own = imm.inputMethodList.firstOrNull { it.packageName == packageName } ?: return@swallow
            if (imm.currentInputMethodSubtype?.getExtraValueOf(SUBTYPE_LAYOUT_KEY) == layoutId) return@swallow
            for (i in 0 until own.subtypeCount) {
                val subtype = own.getSubtypeAt(i)
                if (subtype.getExtraValueOf(SUBTYPE_LAYOUT_KEY) == layoutId) {
                    switchInputMethod(own.id, subtype)
                    return@swallow
                }
            }
        }
    }

    private var announcedAt = Long.MIN_VALUE / 2

    // ---- dictation ----

    /**
     * The mic key is on the bottom row of plain text fields when the user wants it and an add-on is installed (a package
     * lookup; a missing add-on shows no dead key). Called when a field starts and when a setting changes.
     */
    private fun updateVoiceKey() {
        val want = prefs.voiceKey && addonInstalled()
        if (session.voiceKey != want) {
            session.voiceKey = want
            refreshLayout()
        }
    }

    /**
     * Whether an add-on is installed. Asking costs package lookups, so the answer is kept until the next field starts: an add-on
     * installed or removed meanwhile shows up with the next field, not in the middle of typing (and not on every setting change).
     */
    private fun addonInstalled(): Boolean =
        addonInstalled ?: orElse(false) { voice.availability() != VoiceClient.Availability.NOT_INSTALLED }.also { addonInstalled = it }

    private var addonInstalled: Boolean? = null

    /** Shows the dictation on the mic key and on the strip. */
    private fun renderDictation(ui: DictationUi) {
        keyboardView?.setDictation(ui.phase, ui.problem)
        val status = when (ui.phase) {
            DictationPhase.IDLE -> null
            DictationPhase.CONNECTING -> VoiceStripStatus(getString(R.string.voice_status_starting), transcript = false)
            DictationPhase.LISTENING ->
                if (ui.partial.isNotEmpty()) VoiceStripStatus(ui.partial, transcript = true)
                else VoiceStripStatus(getString(R.string.voice_status_listening), transcript = false)
            DictationPhase.WORKING ->
                if (ui.partial.isNotEmpty()) VoiceStripStatus(ui.partial, transcript = true)
                else VoiceStripStatus(getString(R.string.voice_status_working), transcript = false)
            DictationPhase.ERROR -> {
                val problem = ui.problem ?: DictationProblem.FAILED
                VoiceStripStatus(
                    getString(problemText(problem)),
                    transcript = false,
                    actionLabel = when (problem.action) {
                        DictationAction.GET_ADDON -> getString(R.string.voice_action_get)
                        DictationAction.OPEN_SETUP -> getString(R.string.voice_action_setup)
                        DictationAction.NONE -> null
                    },
                )
            }
        }
        strip?.setVoiceStatus(status)
        updateStrip()
    }

    private fun problemText(problem: DictationProblem): Int = when (problem) {
        DictationProblem.ADDON_MISSING -> R.string.voice_problem_addon_missing
        DictationProblem.ADDON_UNTRUSTED -> R.string.voice_problem_addon_untrusted
        DictationProblem.ADDON_VERSION -> R.string.voice_problem_addon_version
        DictationProblem.MIC_PERMISSION -> R.string.voice_problem_mic_permission
        DictationProblem.NO_MODEL -> R.string.voice_problem_no_model
        DictationProblem.MIC_BLOCKED -> R.string.voice_problem_mic_blocked
        DictationProblem.MIC_UNAVAILABLE -> R.string.voice_problem_mic_unavailable
        DictationProblem.NO_SPEECH -> R.string.voice_problem_no_speech
        DictationProblem.FAILED -> R.string.voice_problem_failed
    }

    /** The pill on the strip: open the page the add-on is downloaded from, or the add-on's own setup screen. */
    private fun onVoiceAction() {
        val problem = dictation.ui.problem ?: return
        val intent = when (problem.action) {
            DictationAction.GET_ADDON -> VoiceClient.installIntent()
            DictationAction.OPEN_SETUP -> VoiceClient.onboardingIntent(voice.resolvePackage() ?: io.github.namanwtf.kaon.voiceclient.VoiceProtocol.ADDON_PACKAGE)
            DictationAction.NONE -> return
        }
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // no browser, or the add-on screen is gone: the problem stays on the strip, there is nothing more to do here
        } catch (_: SecurityException) {
        }
        dictation.dismissProblem()
    }

    private inner class ServiceDictationHost : DictationHost {
        override fun canDictate(): Boolean = logic.dictationAllowed
        override fun language(): String = dictationLanguage(session.language().locale, prefs.voiceAutoLanguage)
        override fun livePartials(): Boolean = prefs.voiceLiveText
        override fun insert(text: String, language: String?): Boolean = logic.insertDictation(text, language)
        override fun onChanged(ui: DictationUi) = renderDictation(ui)
        override fun onLevel(level: Float) {
            keyboardView?.setDictationLevel(level)
        }
    }

    private class HandlerTimer(private val handler: Handler) : DictationTimer, SwipeTypingController.SwipeReleaseTimer {
        override fun postDelayed(delayMs: Long, task: Runnable) {
            handler.postDelayed(task, delayMs)
        }

        override fun cancel(task: Runnable) = handler.removeCallbacks(task)
    }

    // ---- KeyboardListener ----

    override fun onMic() = dictation.onMicTapped()

    override fun onText(text: String, key: KeyDef, fromPopup: Boolean) {
        dictation.onUserTyped()
        logic.onText(text)
    }

    override fun onDelete(repeatCount: Int) {
        dictation.onUserTyped()
        logic.onDelete(repeatCount)
    }

    override fun onSpace() {
        dictation.onUserTyped()
        logic.onSpace()
    }

    override fun onEnter() {
        dictation.onUserTyped()
        logic.onEnter()
    }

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
        override fun onFlickWord(word: String) {
            dictation.onUserTyped()
            logic.onFlickWord(word)
        }

        override fun onFlickSymbol(text: String) {
            dictation.onUserTyped()
            logic.onText(text)
        }

        override fun onFlickLayer(target: LayerKind) = onLayerSwitch(target)

        override fun onDeleteWord(words: Int): Boolean {
            dictation.onUserTyped()
            return logic.deleteWord(words)
        }

        override fun onSpaceSwipe(forward: Boolean): Boolean {
            val next = session.adjacentLanguage(prefs.enabledLayouts, forward) ?: return false
            setLanguage(next) // the same path as the globe key: announced to the system, the logic and the swipe decoder follow
            return true
        }

        override fun onUndoWordDeletion() {
            logic.undoWordDeletion()
        }

        override fun canUndoWordDeletion(): Boolean = logic.canUndoWordDeletion()

        override fun onTrackpadStart() = logic.beginCursorBurst()

        override fun onTrackpadMove(columns: Int, rows: Int) = logic.moveCursor(columns, rows)

        override fun onTrackpadEnd() = logic.endCursorBurst()
    }

    companion object {
        /** Key in a subtype's extra value that names the layout, e.g. `KeyboardLayoutSet=de_qwertz`. */
        const val SUBTYPE_LAYOUT_KEY = "KeyboardLayoutSet"

        /** How long after announcing a language to the system its answers are not read as a choice made in the picker. */
        private const val ANNOUNCE_WINDOW_MS = 1500L
    }
}
