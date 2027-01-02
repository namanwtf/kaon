package io.github.namanwtf.kaon.ime

import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import androidx.annotation.RequiresApi
import io.github.namanwtf.kaon.ime.autofill.ChipField
import io.github.namanwtf.kaon.ime.autofill.InlineAutofill
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.Window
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
import io.github.namanwtf.kaon.dictation.DictationStyle
import io.github.namanwtf.kaon.dictation.DictationTexts
import io.github.namanwtf.kaon.dictation.DictationTimer
import io.github.namanwtf.kaon.dictation.DictationUi
import io.github.namanwtf.kaon.dictation.HinglishVoice
import io.github.namanwtf.kaon.dictation.KeyboardVoiceEngine
import io.github.namanwtf.kaon.dictation.VoiceSetupLauncher
import io.github.namanwtf.kaon.dictation.dictationLanguage
import io.github.namanwtf.kaon.dictation.voiceOffered
import io.github.namanwtf.kaon.gesture.FlickPredictors
import io.github.namanwtf.kaon.gesture.FlickWord
import io.github.namanwtf.kaon.gesture.GestureConfig
import io.github.namanwtf.kaon.gesture.KeyboardGestureInterpreter
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.SwipeContextSource
import io.github.namanwtf.kaon.ime.swipe.SwipeRecordStore
import io.github.namanwtf.kaon.ime.swipe.SwipeOutcomesPair
import io.github.namanwtf.kaon.ime.swipe.SwipeRecorder
import io.github.namanwtf.kaon.ime.swipe.SwipeTypingController
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore
import io.github.namanwtf.kaon.keyboard.custom.UserLayouts
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
import io.github.namanwtf.kaon.keyboard.BigScreenWidth
import io.github.namanwtf.kaon.keyboard.FloatPlace
import io.github.namanwtf.kaon.keyboard.FloatPlaces
import io.github.namanwtf.kaon.keyboard.FloatingKeyboard
import io.github.namanwtf.kaon.keyboard.FloatingKeyboardFrame
import io.github.namanwtf.kaon.keyboard.SpaceBarText
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.GestureHost
import io.github.namanwtf.kaon.keyboard.KeyDef
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.KeyboardListener
import io.github.namanwtf.kaon.keyboard.KeyboardSession
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.ClipboardPanelView
import io.github.namanwtf.kaon.keyboard.EditingPanelView
import io.github.namanwtf.kaon.langpacks.EmojiPacks
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.langpacks.PredictionPacks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiCategory
import io.github.namanwtf.kaon.keyboard.emoji.EmojiController
import io.github.namanwtf.kaon.keyboard.emoji.EmojiHooks
import io.github.namanwtf.kaon.keyboard.emoji.EmojiItem
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiRepository
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSection
import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSupport
import io.github.namanwtf.kaon.keyboard.emoji.UndoChipState
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.keyboard.OneHandedMode
import io.github.namanwtf.kaon.keyboard.SplitGap
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.keyboard.PopupActions
import io.github.namanwtf.kaon.keyboard.ShiftState
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.TranslateBarView
import io.github.namanwtf.kaon.keyboard.SwipeTypingHost
import io.github.namanwtf.kaon.keyboard.VoiceStripStatus
import io.github.namanwtf.kaon.keyboard.theme.BackdropDrawable
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.keyboard.touch.TouchKeys
import io.github.namanwtf.kaon.keyboard.touch.WordTaps
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.swipe.SwipeContextPrior
import io.github.namanwtf.kaon.swipe.SwipeHandOffset
import io.github.namanwtf.kaon.vault.Vault
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.directboot.BeforeUnlock
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import java.io.File

/** Where the keyboard gets its [SuggestionProvider]: the real prediction engine unless a test or tool replaces [factory]. */
object SuggestionProviders {
    @Volatile
    var factory: (Context) -> SuggestionProvider = { KaonPrediction.suggestionProvider(it) }

    /** The keyboard's before the first unlock after a restart: the dictionaries in the APK only, nothing learned (tests may replace it). */
    @Volatile
    var beforeUnlock: (Context) -> SuggestionProvider = { KaonPrediction.suggestionProviderBeforeUnlock(it) }
}

/**
 * Kaon's input method. Owns the keyboard view and suggestion strip, reads the field's [EditorInfo], and wires key presses
 * into [InputLogic]. All typing behaviour lives in [InputLogic]; all drawing in [KeyboardView].
 *
 * It is `directBootAware`: it also runs before the first unlock after a restart (the lock screen's password field, apps that
 * run before the unlock), when the app's credential-encrypted storage cannot be read. It is then built for that ([build],
 * [beforeUnlock]): its settings are the copy of the look and layout settings in device-protected storage (in memory, see
 * [BeforeUnlock]), the suggestions come from the dictionaries in the APK only, everything typed is incognito, and no store of
 * learned or personal data, no stats, no voice typing, no copied text and no settings screen is opened: nothing of the app's
 * own storage but that one copy ([AppStorage]). When the phone is unlocked ([Intent.ACTION_USER_UNLOCKED], or found unlocked
 * when a field starts) it is built again in full ([becomeUnlocked]), in place. With "Work before first unlock after a restart"
 * off it hands the field to another keyboard before the unlock instead ([stepAside]). docs/PRIVACY.md, "Before the first unlock".
 */
class KaonInputMethodService : InputMethodService(), KeyboardListener, InputLogic.Listener {

    private lateinit var prefs: KaonPrefs
    private lateinit var repo: LayoutRepository
    private lateinit var session: KeyboardSession
    private lateinit var logic: InputLogic
    private lateinit var stats: TypingStats
    private lateinit var provider: SuggestionProvider
    private lateinit var swipe: SwipeTypingController

    /** "Record my swipes to improve swipe typing"; null before the first unlock. */
    private var swipeRecorder: SwipeRecorder? = null

    /** "Learn where you swipe": pairs each swipe with the word kept, for [TouchKeys.learnSwipe]; null before the first unlock. */
    private var swipeOffsets: SwipeRecorder? = null
    private var gestures: KeyboardGestureInterpreter? = null
    private lateinit var voice: VoiceClient
    private lateinit var dictation: DictationController
    private lateinit var mainHandler: Handler

    /** "Learn how you type" (see [TouchKeys]); the model is read in the background and saved like the learned words. */
    private lateinit var touch: TouchKeys

    private var container: BigScreenFrame? = null

    /**
     * The floating keyboard (see [applyFloating]): made the first time the keyboard floats, then the input view while it
     * floats, with [container] in its panel. [floatingApplied]: the input view is it now. [windowFloating]: the window
     * covers the whole screen for it (see [configureFloatingWindow]). [floatPlaceText]: the stored places the panel's place
     * was read from or written as (a write of the keyboard's own is not applied again).
     */
    private var floatFrame: FloatingKeyboardFrame? = null
    private var floatingApplied = false
    private var windowFloating = false
    private var floatPlaceText: String? = null

    /**
     * The input area the floating keyboard made fill the window ([floatArea]; the system makes a new one after a configuration
     * change) and that area's own height before ([inputAreaHeight], given back to it when the keyboard docks).
     */
    private var floatArea: View? = null
    private var inputAreaHeight: Int? = null

    /**
     * The configuration changed and the system has made a new window that waits for [onCreateInputView]: until then the views
     * here belong to the old one, so docking or floating only moves them, never makes them the input view.
     */
    private var viewsStale = false

    /** Kaon's texts in the user's language while a translation is on the phone (langpacks/UiPacks); else Android's own. */
    private var uiResources: android.content.res.Resources? = null
    private var uiSeen = io.github.namanwtf.kaon.langpacks.UiPacks.version

    override fun getResources(): android.content.res.Resources {
        val base = super.getResources()
        return io.github.namanwtf.kaon.langpacks.UiPacks.resources(this, base, uiResources).also { if (it !== base) uiResources = it }
    }

    /** The window's own navigation bar colour and icons, given back while the keyboard floats (see [applyWindowNavigation]). */
    private var ownNavigationBarColor: Int? = null
    private var ownLightNavigationBars: Boolean? = null

    /** Inside [onCreateInputView]: the system sets the view it returns, so [applyFloating] must not set one itself. */
    private var creatingInputView = false
    private val insetLoc = IntArray(2)
    private val insetRect = Rect()
    private var keyboardView: KeyboardView? = null
    private var strip: SuggestionStripView? = null
    private var panel: EmojiPanelView? = null
    private lateinit var emoji: EmojiController

    /** The stickers' pictures while the emoji panel is open (docs/STICKERS.md); read on their own worker, gone when idle. */
    private lateinit var stickerThumbs: io.github.namanwtf.kaon.keyboard.stickers.StickerThumbs
    private val stickerWorker by lazy { EmojiHooks.executor() }

    /** The stickers on the phone were asked for in this opening of the panel. */
    private var stickersAsked = false

    /** Undo and redo, the toolbar's buttons, the editing keys and selecting with the trackpad (see [EditingTools]). */
    private lateinit var editing: EditingTools
    private var editPanel: EditingPanelView? = null

    /** The translation bar (docs/TRANSLATE.md): closed, and nothing of it made but this object, until its toolbar button is tapped. */
    private lateinit var translateBar: TranslateBar
    private var translateColumn: ViewGroup? = null
    private var translateView: TranslateBarView? = null

    /** The writing help panel (docs/WRITING_HELP.md): closed, and nothing of it made but this object, until its button is tapped. */
    private lateinit var writingPanel: WritingPanel
    private var writingView: io.github.namanwtf.kaon.keyboard.WritingPanelView? = null

    private var profile: InputProfile = InputProfile.NONE
    internal var theme: KeyboardTheme? = null
        private set

    /**
     * Learned email addresses, phone numbers and addresses (see [PersonalChips]); [personalShown]: they are on the strip now.
     * Null before the first unlock (nothing personal is read or learned then), and so is [personalStore].
     */
    private var personal: PersonalChips? = null
    private var personalStore: io.github.namanwtf.kaon.personal.PersonalDetailsStore? = null
    private var personalShown = false

    /** Asks for the bar again when the user's own words and shortcuts are read or changed (removed when the service ends). */
    private var ownReady: Runnable? = null

    /** The user's own words and shortcuts, and the model of how they type: null before the first unlock (never opened then). */
    private var ownStore: io.github.namanwtf.kaon.shortcuts.OwnWordsStore? = null
    private var touchStore: TouchModelStore? = null

    /**
     * Built for before the first unlock after a restart (see the class comment): nothing of the app's storage is opened but
     * the copy of the look and layout settings. False once the phone is unlocked (the keyboard is then built again in full).
     */
    internal var beforeUnlock = false
        private set

    /**
     * Before the first unlock with "Work before first unlock after a restart" off: the keyboard hands each field to another
     * keyboard that works then (see [stepAside]); its own settings are then every default, nothing is copied.
     */
    internal var steppingAside = false
        private set

    /** Told when the phone is unlocked, while the keyboard is built for before it ([watchUnlock]). */
    private var unlockWatch: android.content.BroadcastReceiver? = null

    /** The autofill chips on the bar (Android 11+, see [InlineAutofill]); the strip is shown while they are. */
    internal val autofill by lazy { InlineAutofill(this) { updateStrip() } }

    /**
     * Whether method.xml tells Android this keyboard shows autofill chips (R.bool.kaon_inline_autofill); read once. False: no
     * chip code runs at all (Android never asks). Tests of the chip code set it before the views are made.
     */
    internal var chipsDeclared = false

    // Several preferences can change in one go ("reset all" removes every key, one notification each): apply them once.
    private val applyRunnable = Runnable { applySettings(animateTheme = true) }

    private val prefListener = KaonPrefs.Listener { key ->
        // the floating keyboard's place, as the keyboard itself just stored it at the end of a drag: nothing to apply
        if (key == KaonPrefs.Keys.FLOATING_PLACE && prefs.floatingPlace == floatPlaceText) return@Listener
        // the settings app (the languages screen, "reset all") changed the current language: the open keyboard follows
        if (key == null || key == KaonPrefs.Keys.CURRENT_LAYOUT) storedLanguageSeen = prefs.currentLayout
        if ((key == null || key == KaonPrefs.Keys.CURRENT_LAYOUT) && prefs.currentLayout != session.languageId) followStoredLanguage()
        // Kaon's incognito switch changed (the toolbar, the settings): the spell checker follows at once, in this field too
        if (key == null || key == KaonPrefs.Keys.INCOGNITO_FORCE) updateSpellCheckGate()
        // "Next-word suggestions in downloaded languages" switched: LanguagePacks.changed() lets go of every dictionary and table
        // the keyboard holds (those of the APK's languages too), so the next question reads them again, the packs' with their
        // pairs or without (LanguagePacks.dictionarySource); the switch only changes what the packs' languages read
        if ((key == null || key == KaonPrefs.Keys.NEXT_WORD_PACK_LANGUAGES) && !beforeUnlock && prefs.nextWordPackLanguages != packPairsSeen) {
            packPairsSeen = prefs.nextWordPackLanguages
            LanguagePacks.changed()
        }
        // "Keep a clipboard history" switched off (the switch, a reset, a restored file): the history is deleted at once
        if ((key == null || key == KaonPrefs.Keys.CLIPBOARD_HISTORY) && !beforeUnlock) {
            if (!prefs.clipboardHistory) forgetClipHistory() else checkClipMark() // on: only if turned on in this install
        }
        mainHandler.removeCallbacks(applyRunnable)
        mainHandler.post(applyRunnable)
    }

    /** [KaonPrefs.nextWordPackLanguages] as the packs' dictionaries were last read with it (see [prefListener]). */
    private var packPairsSeen = KaonPrefs.Defaults.NEXT_WORD_PACK_LANGUAGES

    /** Whether the field of the last [onStartInput] is one where nothing may be learned (incognito, password). */
    private var fieldPrivate = false

    /** Tells the spell checker whether the current field may be looked at (see [io.github.namanwtf.kaon.spell.SpellCheckGate]). */
    private fun updateSpellCheckGate() {
        io.github.namanwtf.kaon.spell.SpellCheckGate.fieldStarted(fieldPrivate || orElse(true) { prefs.incognitoForce })
    }

    override fun onCreate() {
        super.onCreate()
        mainHandler = Handler(Looper.getMainLooper())
        build()
        InputViewEvents.state { "service created, language ${session.languageId}, system subtype ${systemSubtypeForLog()}" }
        io.github.namanwtf.kaon.spell.SpellCheckGate.keyboard(running = true)
    }

    /** The layout of the system's current subtype for this keyboard, for the debug build's state lines only. */
    private fun systemSubtypeForLog(): String = orElse("?") {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.currentInputMethodSubtype?.getExtraValueOf(SUBTYPE_LAYOUT_KEY) ?: "none"
    }

    /**
     * Makes everything the keyboard needs: in full once the phone has been unlocked since it started, otherwise for before the
     * first unlock (see the class comment), when nothing below may open the app's credential-encrypted storage ([AppStorage]).
     */
    private fun build() {
        beforeUnlock = !AppStorage.isUnlocked(this)
        val locked = beforeUnlock
        if (locked) {
            // the look and layout the user chose (the copy in device-protected storage), in memory; with the switch off, every default
            val allowed = BeforeUnlock.allowed(this)
            steppingAside = !allowed
            // one line, no user data: what the switch said (the emulator check reads it)
            swallow { android.util.Log.i("KaonDirectBoot", if (allowed) "before the first unlock: working with the copy" else "before the first unlock: switch off, handing over") }
            prefs = KaonPrefs(BeforeUnlock.settingsBeforeUnlock(this, withCopy = allowed))
            watchUnlock()
        } else {
            steppingAside = false
            prefs = KaonPrefs.from(this)
            prefs.migrate() // settings stored by an older version, brought up to date once
            packPairsSeen = prefs.nextWordPackLanguages
        }
        // the built-in layouts and the user's own (before the unlock a custom layout reads as its base layout)
        repo = LayoutRepository(UserLayouts.source(this))
        customLayoutsSeen = CustomLayoutStore.version
        session = KeyboardSession(repo)
        storedLanguageSeen = prefs.currentLayout
        session.setLanguage(prefs.currentLayout)
        provider = SafeSuggestionProvider(if (locked) SuggestionProviders.beforeUnlock(this) else SuggestionProviders.factory(this))
        logic = InputLogic(provider, this)
        // before the unlock nothing is counted (the totals are in credential-encrypted storage, and nothing typed then is kept)
        stats = if (locked) TypingStats(io.github.namanwtf.kaon.stats.MemoryStatsStore()) else TypingStats.get(this)
        if (!locked) logic.stats = stats
        val flicks = if (locked) FlickPredictors.beforeUnlock(this) else FlickPredictors.factory(this)
        logic.flickPredictor = SafeFlickPredictor(flicks).also { f -> f.setLanguageHint { provider.currentLanguage() } }
        val main = mainHandler
        // the dictionary and the learned words are read on a background thread: when they are in, ask for suggestions again
        val askAgain = Runnable { main.post { if (inputViewStarted) logic.refresh() } }
        // the languages typed at once are known for sure once their dictionaries are in: the space bar changes only if they differ
        val providerReady = Runnable {
            main.post {
                InputViewEvents.state { "suggestions ready, input view started: $inputViewStarted" }
                if (inputViewStarted) {
                    provider.onLoadDone() // what was typed while it loaded is learned, whether or not the bar asks again
                    logic.refresh()
                    keyboardView?.let { if (prefs.mixLanguages && spaceBarPartners() != shownPartners) applySpaceBar(it) }
                }
            }
        }
        (provider as? ReadyNotifier)?.setReadyListener(providerReady)
        (logic.flickPredictor as? ReadyNotifier)?.setReadyListener(askAgain)
        if (!locked) {
            // the clipboard history: on only if turned on in this install (its mark found now; if not, asked again on the
            // history's thread, after a mark the settings may be making this very moment, before the switch goes back off)
            if (prefs.clipboardHistory) {
                clipMarked = ClipboardHistoryStore.marked(this)
                if (!clipMarked) checkClipMark()
            }
            Vault.warmUp(this) // the learned-data key, unwrapped on a background thread: nothing on the main thread waits for it
            val details = KaonPrediction.personalDetails(this).also { it.onReady = askAgain }
            personalStore = details
            val chips = PersonalChips(details)
            chips.enabled = prefs.learnPersonal
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            chips.locked = { keyguard != null && (keyguard.isKeyguardLocked || keyguard.isDeviceLocked) } // nothing learned or offered
            personal = chips
            logic.personal = chips
            // the user's own text shortcuts (Settings, "Your words and shortcuts"): read in the background, offered on the bar
            val own = KaonPrediction.ownWords(this)
            ownStore = own
            logic.shortcuts = ShortcutOffers { own.now() }.also { it.locked = chips.locked } // nor over the lock screen
            own.listeners += askAgain
            ownReady = askAgain
        } else {
            // before the unlock: no personal details, no own words or shortcuts (they could not be read, and nothing is learned)
            personal = null
            personalStore = null
            ownStore = null
            ownReady = null
        }
        val timer = HandlerTimer(main)
        swipe = SwipeTypingController(
            if (locked) KaonPrediction.swipeWordSourceBeforeUnlock(this) { prefs.swipeElisions } else KaonPrediction.swipeWordSource(this),
            deliver = { main.post(it) }, timer = timer, guard = if (locked) NoNeuralBeforeUnlock else NeuralGuards.get(this),
        )
        swipe.output = SwipeTypingController.Output { closeToolbarForTyping(); logic.onSwipeWords(it) }
        // "Record my swipes to improve swipe typing": never before the first unlock (nothing is kept then, and the store's folder
        // is in the credential-encrypted storage), nor while the lock screen is up (a reply typed over it); the recorder holds
        // nothing while the setting is off
        // (checked when the stroke comes and again when it is written; "Never learn" or another field also stops it there)
        val recorderKeyguard = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val recorder = if (locked) {
            null
        } else {
            val store = SwipeRecordStore.get(this)
            SwipeRecorder(
                recordableNow = {
                    val overLock = recorderKeyguard != null && (recorderKeyguard.isKeyguardLocked || recorderKeyguard.isDeviceLocked)
                    !overLock && logic.swipeRecordable
                },
                generation = { store.generation },
            ) { r -> store.add(r) }.also { it.enabled = recordingOn(store) }
        }
        swipeRecorder = recorder
        // "Learn where you swipe": the same pairing of each stroke with the word finally kept, handed to the learned taps' model
        // (never before the first unlock, never in a field that does not learn; nothing held while the setting is off)
        val offsets = if (locked) {
            null
        } else {
            SwipeRecorder(
                recordableNow = {
                    val overLock = recorderKeyguard != null && (recorderKeyguard.isKeyguardLocked || recorderKeyguard.isDeviceLocked)
                    !overLock && logic.swipeRecordable
                },
                needsPlaces = false,
            ) { r ->
                SwipeHandOffset.measure(r.xs, r.ys, r.xs.size, r.layout(), r.word)?.let { touch.learnSwipe(r.layoutId, it[0], it[1]) }
            }.also { it.enabled = prefs.swipeLearnOffset }
        }
        swipeOffsets = offsets
        logic.swipeOutcomes = SwipeOutcomesPair.of(recorder, offsets)
        swipe.strokeOutput = if (recorder == null && offsets == null) null else SwipeTypingController.StrokeOutput { stroke, layout, lang, words ->
            // nothing at all while both settings are off (not even the language looked up)
            for (r in listOfNotNull(recorder, offsets)) {
                if (r.enabled) r.onStroke(stroke.xs, stroke.ys, stroke.ts, stroke.size, layout, lang, KdicDictionaries.languageOf(lang), words)
            }
        }
        swipe.offsetSource = if (locked) null else ({ touch.swipeOffset() })
        swipe.preview = { keyboardView?.showSwipePreview(it) }
        val swipeContext = SwipeContextSource(
            KaonPrediction.dictionaries(this), if (locked) null else KaonPrediction.learnedData(this), nextWordData = { prefs.nextWordLanguageData },
            params = { if (prefs.swipeSharper) SwipeContextPrior.Params.SHARPER else SwipeContextPrior.Params() },
            // "Read the words before with Better suggestions": only a model the bar's engine has open (nothing is opened here)
            modelContext = { prefs.swipeModelContext }, models = { if (locked) null else PredictionPacks.modelIfOpen(it) },
            elisions = { prefs.swipeElisions },
        )
        swipe.priorSource = { lang ->
            // off: the one word before, exactly as in 0.1.36
            if (prefs.swipeModelContext) swipeContext.priorFor(lang, logic.swipeContextWord(), logic.swipeContextWords())
            else swipeContext.priorFor(lang, logic.swipeContextWord())
        }
        voice = VoiceClient(this)
        // voice typing: built in (the downloaded model), or the older add-on when the user chose it for now; nothing loads until a tap.
        // Before the unlock there is none: the speech model is in credential-encrypted storage, and the setup cannot open.
        val engine = if (locked) NoVoiceBeforeUnlock else KeyboardVoiceEngine.forKeyboard(this, voice, main, { prefs.voiceUseAddon }) {
            // the layout being typed on, as a voice pack hears it: with its pack on the phone, the tap needs no speech model
            session.language().let { l -> io.github.namanwtf.kaon.dictation.spokenLanguageOf(l.id, l.locale.ifEmpty { null }) }
        }
        dictation = DictationController(engine, ServiceDictationHost(), timer)
        val emojiRepo = EmojiRepository(
            // which emoji the phone can draw is cached in credential-encrypted storage: before the unlock it is worked out in memory
            // the APK's emoji files, then the emoji names of the language packs on the phone
            LanguagePacks.emojiSource(this, assets), if (locked) null else File(AppStorage.cacheDir(this), "emoji_support.bin"), EmojiHooks.executor(),
            { main.post(it) }, EmojiHooks.probe(),
            { Triple(Build.VERSION.SDK_INT, Build.FINGERPRINT, EmojiSupport.fontStamp()) },
        )
        // the recent emoji: none before the unlock, and none kept (nothing typed then is remembered)
        val emojiStore = if (locked) EmojiStore(io.github.namanwtf.kaon.directboot.MemoryPreferences()) else EmojiStore.from(this)
        // the recent stickers: in the same small file, apart from the emoji; none before the unlock (no sticker is shown then)
        val stickerStore = if (locked) null else EmojiStore.stickers(this)
        emoji = EmojiController(emojiRepo, emojiStore, EmojiHost(), stickerStore)
        stickerThumbs = io.github.namanwtf.kaon.keyboard.stickers.StickerThumbs(stickerWorker, { main.post(it) }) {
            panel?.invalidate()
            strip?.takeIf { it.search?.stickers != null }?.invalidate()
        }
        editing = EditingTools(this, logic, prefs, EditingHost())
        translateBar = TranslateBar(this, logic, TranslateHost())
        writingPanel = WritingPanel(this, logic, WritingHost())
        if (locked) {
            touchStore = null
            touch = TouchKeys(io.github.namanwtf.kaon.keyboard.touch.TouchModel()) // the keyboard's own key detection, nothing learned
        } else {
            val store = TouchModelStore.get(this).also { it.load() }
            touchStore = store
            touch = TouchKeys(store.model, ready = { store.loaded }, onLearned = store::changed)
        }
        // where the letters of the word being typed were tapped, for spatial auto-correct (memory only, one word at a time)
        WordTaps().also { touch.wordTaps = it; logic.wordTaps = it }
        prefs.addListener(prefListener)
        // a language stored while the keyboard was being built (above, before the listener) is not missed
        if (prefs.currentLayout != storedLanguageSeen) {
            storedLanguageSeen = prefs.currentLayout
            session.setLanguage(prefs.currentLayout)
        }
        CustomLayoutStore.listeners.add(customLayoutsListener)
        chipsDeclared = InlineAutofill.declared(this)
        if (chipsDeclared) chipThemeCache = SystemPalette.resolve(this, prefs)
    }

    /** Lets go of what [build] made (the service ends, or is built again after the unlock). Opens no store that was not open. */
    private fun teardown() {
        mainHandler.removeCallbacks(undoTick)
        mainHandler.removeCallbacks(subtypeCheck)
        mainHandler.removeCallbacks(releaseEmoji)
        mainHandler.removeCallbacks(cancelHeldKeys)
        emoji.release()
        stickerThumbs.clear()
        prefs.removeListener(prefListener)
        CustomLayoutStore.listeners.remove(customLayoutsListener)
        ownReady?.let { r -> ownStore?.listeners?.remove(r) }
        ownReady = null
        mainHandler.removeCallbacks(applyRunnable)
        dictation.release()
        forgetHeld()
        heldAsking = false
        heldNoticePending = 0
        heldNoticeShown = 0
        mainHandler.removeCallbacks(heldNoticeOver)
        updateKeepScreenOn()
        translateBar.release()
        writingPanel.release()
        clipPanelOpen = false
        clipPanel?.clear()
        clipCapture.clear() // the clips of this visit were never sealed: they go with the keyboard
        clipHistory?.let { it.listener = null; it.release(clipKeepMs()) }
        clipHistory = null
        swipe.release()
        provider.release()
        personalStore?.release()
        logic.releaseFlickWords()
        unwatchUnlock()
        stats.flush() // last, and it never throws: nothing above can be skipped because of it
    }

    /** The service has ended: nothing posted before may build it again. */
    private var destroyed = false

    override fun onDestroy() {
        InputViewEvents.state { "service destroyed" }
        destroyed = true
        io.github.namanwtf.kaon.spell.SpellCheckGate.keyboard(running = false)
        teardown() // also lets go of the screen kept on while dictating
        super.onDestroy()
    }

    // ---- before the first unlock after a restart ----

    /** Listens for the unlock while the keyboard is built for before it (a broadcast only registered receivers get). */
    private fun watchUnlock() {
        if (unlockWatch != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // a post that comes after the service ended does nothing (destroyed)
                if (intent.action == Intent.ACTION_USER_UNLOCKED) mainHandler.post { if (!destroyed) becomeUnlocked() }
            }
        }
        swallow {
            androidx.core.content.ContextCompat.registerReceiver(
                this, receiver, android.content.IntentFilter(Intent.ACTION_USER_UNLOCKED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            unlockWatch = receiver
        }
    }

    private fun unwatchUnlock() {
        val receiver = unlockWatch ?: return
        unlockWatch = null
        swallow { unregisterReceiver(receiver) }
    }

    /**
     * The phone has been unlocked since the keyboard was built for before the unlock: it is built again in full (the settings,
     * the learned words, everything), in place. A keyboard on screen gets new views at once and the field it is in starts again
     * on them; what was being typed is kept in the field (its composing word is committed first). [restart] false: the field is
     * being started anyway (called from its start). Nothing happens if the phone is still locked or the keyboard is already the
     * full one. Main thread.
     */
    internal fun becomeUnlocked(restart: Boolean = true) {
        if (destroyed || !beforeUnlock || !AppStorage.isUnlocked(this)) return
        val field = if (restart && inputViewStarted) lastEditorInfo else null
        if (inputViewStarted) {
            logic.finishInput() // the word being typed stays in the field as it is
            inputViewStarted = false
        }
        keyboardView?.cancelTouches()
        teardown()
        appLanguagesMade = null
        build()
        if (container != null) swallow { setInputView(onCreateInputView()) }
        if (field != null) onStartInputView(field, false)
    }

    /** The phone was unlocked without the broadcast being seen (or before it came): checked whenever a field starts. */
    private fun unlockedMeanwhile(): Boolean = beforeUnlock && AppStorage.isUnlocked(this)

    /** Tells Android which keyboard to switch to (a test replaces it). */
    internal var switchKeyboard: (String) -> Unit = { id ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchInputMethod(id)
        } else {
            val token = window?.window?.attributes?.token
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            @Suppress("DEPRECATION")
            if (token != null) imm?.setInputMethod(token, id)
        }
    }

    /**
     * "Work before first unlock after a restart" is off and the phone has not been unlocked since it started: hands the field to
     * another enabled keyboard that can type ([canType]), preferring one that came with the phone, as Android itself did while
     * Kaon could not run then (0.1.25). Android keeps a change of keyboard made before the first unlock in memory only, so after
     * the unlock Kaon is the keyboard again, as with 0.1.25. Asked once per process ([steppedAside]): if the user brings Kaon
     * back before the unlock, it stays, unless Android ended the process in between (then the new one asks again). With no other keyboard that can type, Kaon stays and
     * shows its plain keyboard with every default (nothing read but the switch itself, nothing learned): a phone locked with a
     * password must keep a keyboard to unlock it. Called once Kaon's keyboard is shown (so Android shows the other one in its
     * place): the plain keyboard may be seen for a moment first.
     */
    private fun stepAside() {
        if (!steppingAside || steppedAside) return
        steppedAside = true
        swallow {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@swallow
            val other = handOverTo(imm.enabledInputMethodList, packageName) ?: return@swallow
            switchKeyboard(other.id)
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        // The system calls this again after a rotation, fold or unfold, and the new views start in their built-in default
        // look: whatever theme this service applied to the previous views must be applied to these as well.
        theme = null
        // the shift or caps lock the user set on the old view is put on the new one when the same field starts again
        if (configRestartPending) keyboardView?.shiftState?.takeIf { it != ShiftState.OFF }?.let { carriedShift = it }
        // an open emoji panel is open on the new view too, at the same place
        if (emoji.mode == EmojiController.Mode.PANEL) panel?.let { carriedPanelScroll = it.scrollOffset }
        mainHandler.removeCallbacks(undoTick)
        undoShown = false // the new strip shows nothing yet; refreshUndo puts the chip on it again if there is one
        // the touch model is shared: a view left behind (a fold, a rotation) must not bind it to its own keys if it is measured again
        keyboardView?.touchKeys = null
        val kv = KeyboardView(this)
        kv.listener = this
        kv.gestureHost = ServiceGestureHost()
        kv.swipeHost = LetterKeyForwarder(swipe, provider) { logic.prepareFlickWords(it) }
        kv.touchKeys = touch
        gestures = KeyboardGestureInterpreter(
            view = kv,
            swipeTypingLive = { swipe.isEnabled() },
            symbolsPage = { repo.resolve(session.languageId, LayerKind.SYMBOLS1, FieldVariant.TEXT, false, languageKey = session.languageKey) },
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
        sv.onVoiceClose = ::onHeldClose
        sv.onToolbarItem = ::onToolbarItem
        sv.onToolbarToggle = {
            toolbarOpen = !toolbarOpen
            strip?.toolbarOpen = toolbarOpen
            if (toolbarOpen) emoji.preload()
        }
        sv.onUndoChip = ::onUndoChip
        sv.onSearchResult = { emoji.chooseResult(it); refreshUndo() }
        sv.onSearchBack = { emoji.closeSearch() }
        sv.stickerImage = stickerThumbs::get
        sv.onEmojiSuggestion = { emoji.chooseSuggestion(it); refreshUndo() }
        sv.onMic = ::onMic
        sv.onClipChip = ::onClipChip
        sv.onClipDismiss = { clipDone(); hideClip() }
        val pv = EmojiPanelView(this)
        pv.sizeSource = kv
        pv.listener = PanelListener()
        pv.feedback = { kv.feedback.keyDown(pv, KeyType.TEXT) }
        pv.longPressFeedback = { kv.feedback.longPress(pv) }
        pv.tonesAvailable = { emoji.data?.hasTones(it) == true }
        pv.toneText = { e, t -> emoji.data?.textFor(e, t) ?: e.text }
        pv.stickerImage = { s ->
            if (pv.stickerPx > 0) stickerThumbs.sizePx = pv.stickerPx
            stickerThumbs.get(s)
        }
        pv.visibility = View.GONE
        val ep = EditingPanelView(this)
        ep.sizeSource = kv
        ep.listener = EditingPanelView.Listener { key, repeat -> dictation.onUserTyped(); editing.onEditKey(key, repeat); refreshUndo() }
        ep.feedback = { kv.feedback.keyDown(ep, KeyType.TEXT) }
        ep.visibility = View.GONE
        // the clipboard history's panel, made only once "Keep a clipboard history" is on (off: the views of 0.1.33)
        val cp = if (clipOn()) newClipPanel(kv) else null
        kv.themeObserver = { t ->
            sv.setTheme(t)
            pv.setTheme(t)
            ep.setTheme(t)
            clipPanel?.setTheme(t)
            translateView?.setTheme(t)
            writingView?.setTheme(t)
            applyBackdrop(t)
        }

        // on a big screen (an unfolded foldable, a tablet) this column keeps the strip and the keys at a comfortable width
        val root = BigScreenFrame(this).apply {
            orientation = LinearLayout.VERTICAL
            keyboard = kv
            this.strip = sv // the autofill chips cover it, wherever the translation bar puts it
            // previews and popups of the top row rise into the strip
            clipChildren = false
            clipToPadding = false
            addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(kv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // the emoji panel takes the keys' place while it is open (see renderEmoji)
            addView(pv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // and so do the editing keys (see renderEditing)
            addView(ep, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // and so does the clipboard history (see renderClipboard)
            cp?.let { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            // the microphone stops with the screen, and nothing is written while nobody looks (with "Keep what I said if
            // dictation is interrupted", what was heard still becomes text: written into the very same untouched field, or
            // offered, see interruptDictation)
            onScreenOff = { dictationScreenOff() }
        }
        // From Android 15 (the keyboard window is edge to edge for apps targeting 35+) keep the keys clear of the navigation
        // bar, the rounded corners and any display cutout, on every side (landscape puts the bar at the side). Before that
        // the system already places the window above the navigation bar, so adding the inset again would pad twice.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            // floating, the panel keeps clear of the bars itself (FloatingKeyboardFrame); the column needs no padding
            if (floatingApplied) {
                v.setPadding(0, 0, 0, 0)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, 0, bars.right, bars.bottom)
            } else {
                v.setPadding(0, 0, 0, 0)
            }
            insets
        }
        // A view put in the keyboard window after the system handed out its insets (the views the system asks for again after
        // a change of configuration, such as dark mode switching on) gets none until something asks: without this the column
        // had no padding then, and from Android 15 its bottom row lay under the navigation bar's buttons.
        requestInsetsOnAttach(root)
        container = root
        // the translation bar is made the first time it opens (translateBarView): until then the column is that of 0.1.30
        translateColumn = root
        translateView = null
        translateBar.detach()
        if (translateBar.open) translateBarView()
        // and so is the writing panel (writingPanelView): until then the column is that of 0.1.36
        writingView = null
        writingPanel.detach()
        if (writingPanel.open) writingPanelView()
        keyboardView = kv
        strip = sv
        if (chipsDeclared) autofill.attach(root, sv)
        panel = pv
        editPanel = ep
        clipPanel = cp
        shownSections = null
        toolbarApplied = false
        // a floating keyboard of the views before is left behind with them; the settings below make a new one if it floats
        floatFrame?.listener = null
        floatFrame = null
        floatingApplied = false
        floatPlaceText = null
        viewsStale = false
        sv.toolbarOpen = toolbarOpen
        sv.rtl = session.language().rtl
        creatingInputView = true
        try {
            applySettings(animateTheme = false)
        } finally {
            creatingInputView = false
        }
        kv.setEnterAction(profile.enter)
        refreshLayout()
        // a dictation that is running or has failed is shown on the new mic key and strip as well
        renderDictation(dictation.ui)
        renderEmoji()
        renderEditing()
        renderClipboard()
        showEmojiSuggestions(emoji.suggestions)
        refreshUndo()
        showClip() // a fold or unfold keeps the copied-text chip that was on the old strip
        // floating: the floating keyboard is the input view, the column in its panel; docked: the column, as before
        return floatFrame?.takeIf { floatingApplied } ?: root
    }

    /** Asks the window for its insets again each time [v] is attached to it, so that [v] has them even when it came later. */
    private fun requestInsetsOnAttach(v: View) {
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = ViewCompat.requestApplyInsets(view)
            override fun onViewDetachedFromWindow(view: View) = Unit
        })
        if (v.isAttachedToWindow) ViewCompat.requestApplyInsets(v)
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

    /** [LanguagePacks.version] and [EmojiPacks.version] when the keyboard last looked (see onStartInputView). */
    private var packsSeen = LanguagePacks.version + EmojiPacks.version

    /** [CustomLayoutStore.version] when the layouts were last read (see [customLayoutsChanged]). */
    private var customLayoutsSeen = CustomLayoutStore.version

    /** A layout of the user's own was saved or deleted (on the settings' thread): the keyboard follows on its own thread. */
    private val customLayoutsListener: () -> Unit = {
        mainHandler.post {
            if (!destroyed && CustomLayoutStore.version != customLayoutsSeen) {
                customLayoutsChanged()
                refreshLayout()
                updateSwipe()
            }
        }
    }

    /**
     * Reads the layouts again after a layout of the user's own was saved or deleted: the open one is drawn from its new file
     * (a deleted one as its base layout until the settings move to the base). Never called for whoever makes none.
     */
    private fun customLayoutsChanged() {
        customLayoutsSeen = CustomLayoutStore.version
        repo.invalidate()
        session.setLanguage(session.languageId)
    }

    // ---- the notice for a language whose pack is not on the phone (see PackNotice) ----

    /** Made on the first layout that needs a pack, never for whoever uses only the layouts of 0.1.30. */
    private val packNotices by lazy { PackNotice.from(this, BuildConfig.VERSION_CODE) }

    /** The layout the strip's notice is about, while it is shown; its words and button; [InputLogic.edits] when it came. */
    private var packNoticeFor: String? = null
    private var packNoticeStatus: VoiceStripStatus? = null
    private var packNoticeEdits = 0L

    /** Whether [renderDictation] last put a status of its own on the strip's line (a dictation, or held words and their notices). */
    private var dictationStatusShown = false

    /**
     * At a field's start or a change of language: the notice when the layout in use needs a pack that is not on the phone, and
     * it is due ([PackNotice.due]). For the layouts of 0.1.30 one set lookup, nothing read.
     */
    private fun offerPackNotice() {
        hidePackNotice()
        // a custom layout needs its base layout's pack
        val layout = CustomLayoutIds.baseOf(session.languageId)
        if (!PackNotice.mayNeedPack(layout) || beforeUnlock || !inputViewStarted) return
        if (dictation.ui.phase != DictationPhase.IDLE || profile.isPassword || profile.layer != LayerKind.LETTERS) return
        if (dictationStatusShown) return // words of an interrupted dictation, or a notice about them, keep the strip's line
        val catalog = runCatching { LanguagePacks.catalog(this) }.getOrNull() ?: return
        val pack = catalog.packOf(layout) ?: return
        if (LanguagePacks.ready(this, layout)) return
        val now = System.currentTimeMillis()
        if (!packNotices.due(layout, now)) return
        packNotices.shown(layout, now)
        packNoticeFor = layout
        packNoticeEdits = logic.edits
        // not published yet: said calmly, with no button (a download could not work); typing takes it away
        val label = if (packNotices.unpublished(catalog.release, now)) null else getString(R.string.pack_notice_download)
        val text = packNotices.text(this, layout, pack, catalog.release, now, missingBytes = LanguagePacks.missingBytes(this, pack))
        packNoticeStatus = VoiceStripStatus(text, transcript = false, actionLabel = label)
        strip?.setVoiceStatus(packNoticeStatus)
        updateStrip()
    }

    private fun hidePackNotice() {
        if (packNoticeFor == null) return
        packNoticeFor = null
        packNoticeStatus = null
        if (dictation.ui.phase == DictationPhase.IDLE && !dictationStatusShown) strip?.setVoiceStatus(null)
        updateStrip()
    }

    /** The notice's button: Settings, Languages with the pack's confirmation (the download itself is the settings', on a tap). */
    private fun openPackDownload(layout: String) {
        hidePackNotice()
        if (beforeUnlock) return
        val component = packageManager.getLaunchIntentForPackage(packageName)?.component ?: return
        val intent = Intent().setComponent(component)
            .putExtra(PackNotice.EXTRA_LAYOUT, layout)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        InputViewEvents.state { "input started, restarting: $restarting, connection ${System.identityHashCode(currentInputConnection)}" }
        super.onStartInput(attribute, restarting)
        // unlocked since the keyboard was built for before the unlock (the broadcast not seen yet): the full keyboard now
        if (unlockedMeanwhile()) becomeUnlocked(restart = false)
        // a translation came, went or was chosen in Settings (docs/TRANSLATIONS.md): new views with its texts. Never for whoever
        // never downloads one
        if (io.github.namanwtf.kaon.langpacks.UiPacks.version != uiSeen) {
            uiSeen = io.github.namanwtf.kaon.langpacks.UiPacks.version
            if (container != null) swallow { setInputView(onCreateInputView()) }
        }
        // ("Work before first unlock" off: the hand-over waits for the keyboard to be shown, see onStartInputView)
        // the spell checker answers nothing for a field where nothing may be learned (incognito, password, the incognito switch)
        fieldPrivate = orElse(true) { InputProfile.from(attribute).incognito }
        updateSpellCheckGate()
        if (clipOn()) clipFieldStarts(attribute) // the clipboard history: what waits in memory is kept, or dropped here
    }

    override fun onFinishInput() {
        InputViewEvents.state { "input finished" }
        // the input the dictation was interrupted on is over: its words are never written by themselves into the next one
        heldInputEnded()
        super.onFinishInput()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // shown again (the phone unlocked, say) with words waiting: the strip offers them where it may
        if (held != null || heldNoticePending != 0) commitHeld()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        InputViewEvents.state { "input view started, language ${session.languageId}, stored ${prefs.currentLayout}, system subtype ${systemSubtypeForLog()}" }
        if (unlockedMeanwhile()) becomeUnlocked(restart = false)
        followMissedLanguage()
        // "Work before first unlock" off: another keyboard takes the field once this one is on screen, right after this start.
        // Android shows the new keyboard in its place only when the switch is made while a keyboard is shown (as with the
        // keyboard picker); a switch made in onStartInput, before the show, left the field with no keyboard on screen.
        if (steppingAside && !steppedAside) mainHandler.post { if (!destroyed && steppingAside) stepAside() }
        mainHandler.removeCallbacks(releaseEmoji)
        // a language pack came or went in Settings, Languages: the emoji names read before are read again when next needed
        // (the dictionaries and tables are let go by KaonPrediction itself). Never for whoever adds no language.
        // (an "Emoji in your languages" download came or went: the same)
        if (LanguagePacks.version + EmojiPacks.version != packsSeen) {
            packsSeen = LanguagePacks.version + EmojiPacks.version
            emoji.release()
        }
        // a layout of the user's own was saved or deleted in Settings, Languages: the layouts are read again (never for whoever
        // makes none)
        if (CustomLayoutStore.version != customLayoutsSeen) customLayoutsChanged()
        val freshInfo = info == null || info !== lastEditorInfo
        lastEditorInfo = info
        // the user id of this field's app, read now with its editor info (a later read could be of another app bound meanwhile)
        lastBindingUid = orElse(null) { currentInputBinding?.uid }
        profile = InputProfile.from(info)
        // A rotation, fold or unfold makes the system rebuild the keyboard window and start the input view again with
        // restarting = false, although nothing about the field changed: that is a restart, not a new field.
        val field = Triple(info?.inputType ?: 0, info?.fieldId ?: 0, info?.packageName)
        val configRestart = configRestartPending && field == lastField
        val restart = restarting || configRestart
        configRestartPending = false
        inputViewStarted = true
        InputViewEvents.note("start restarting=$restarting field=${if (field == lastField) "same" else "other"}", started = true)
        // a key held while the input finished (see onFinishInputView): kept when the very same field starts again at once, for
        // its lift to type there; anything else abandons it now (a key lost is better than a key in the wrong box: rows of a
        // list, or the boxes of a code, can share the kind, id and app, and the focus may move on while the key is held)
        var keptHeldKeys = false
        if (heldKeysPending) {
            heldKeysPending = false
            mainHandler.removeCallbacks(cancelHeldKeys)
            if (field == lastField && info != null && sameFieldAsEnded(info)) {
                // only a finger still down keeps the shift; a plain reconnect resets it as any start does
                keptHeldKeys = keyboardView?.holdingTouches == true
                keyboardView?.keepHeldTouches()
            } else {
                keyboardView?.cancelTouches()
            }
        }
        endedField = null
        // an editor info seen before (the window rebuilt by a rotation or fold, or the input restarted with the same info) holds
        // the selection of when it was made: the field's later reports are kept instead
        if (freshInfo) {
            lastSelStart = info?.initialSelStart ?: -1
            lastSelEnd = info?.initialSelEnd ?: -1
        }
        if (!restart) {
            // a new field starts on the letters: the emoji panel, the search and the toolbar close, nothing to undo carries over
            emoji.reset()
            strip?.setEmojiSuggestions(emptyList())
            toolbarOpen = false
            strip?.toolbarOpen = false
            translateBar.close() // the bar translates this field's text: a new field closes it
            writingPanel.close() // and so does the writing panel
            closeClipboardPanel() // and the clipboard history's panel closes
            undoState.update(null, SystemClock.uptimeMillis())
            // "Remember the language for each app" (off by default): the language last used in this app
            Comfort.appLanguage(prefs, { appLanguages }, info?.packageName, packageName, profile, session.languageId) { usableLanguages().map { it.id } }?.let(::openInAppLanguage)
        }
        session.startField(profile.layer, profile.variant, keepPage = restart)
        applyLanguageToLogic()
        personal?.nextVisit = info // a value is counted once per visit of a field
        // learned data that could not be opened when the keyboard started: warm the key up again (nothing if it is ready, being
        // readied, or in its pause after a failure) and, once it is ready, read the held languages again in the background.
        // Before the first unlock there is no learned data at all.
        if (!beforeUnlock) {
            Vault.warmUp(this)
            KaonPrediction.learnedData(this).retryHeld()
        }
        // autofill chips: a different field (also one started without the old one finishing, or a web page's other text box in
        // the same view, told apart by its hint or name) takes the old chips away, and in prose or a search box they wait until
        // something is typed here; the same field going on (a restart, a rotation) keeps both
        chipField = ChipField.of(info?.inputType ?: 0, info?.imeOptions ?: 0)
        val chipName = info?.let { (it.hintText?.toString() ?: "") + "\u0000" + (it.fieldName ?: "") }
        if (!restart || field != lastField || chipName != lastChipName) {
            chipEditsAtStart = logic.edits
            if (chipsDeclared) autofill.clear()
        }
        lastChipName = chipName
        val ic = currentInputConnection
        logic.startInput(
            editing.wrap(
                ic?.let {
                    InputConnectionEditor.forField(it, info?.inputType ?: 0, info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1, freshInfo)
                },
                profile,
                sameField = restart && field == lastField,
                // only the window rebuilt over the same field keeps the undo history: an app that restarts its input may be
                // a new field behind the same id (a web page's fields share one view)
                keepHistory = configRestart,
            ),
            profile,
        )
        // a new field is a new place to write: a dictation of the old one must not land here. A restart in the same field
        // (the app re-reading its state) keeps it; a restart that changed the field's kind or id is a different field.
        // An interrupted dictation still finishing out of sight is not cancelled: its words wait for their own field (held).
        if (!restart || field != lastField) {
            if (dictation.finishingInBackground) dictation.dismissProblem() else dictation.cancel()
        }
        val packNoticeSameField = field == lastField
        lastField = field
        val shiftToKeep = carriedShift
        carriedShift = null
        keyboardView?.let {
            // a key held across the field's new connection keeps the shift it was pressed with (a held shift, a capital)
            if (!restart && !keptHeldKeys) it.resetShift() else if (shiftToKeep != null) it.restoreShift(shiftToKeep)
            it.setEnterAction(profile.enter)
        }
        applySettings(animateTheme = false) // ends in logic.refresh()
        if (chipsDeclared) chipGate()
        refreshLayout()
        renderEmoji()
        renderEditing()
        refreshUndo()
        swipe.invalidate()
        updateSwipe()
        swipe.warmUp()
        // the one look at the clipboard, for the copied-text chip and the clipboard history (where it is on): when a new field
        // starts; and, for the history, a restart that changed the field (a web page's sign-in form going from its user name
        // to its password box) or made it private, so that a password copied for it is never kept (see ClipCapture)
        if (!restart) {
            hideClip()
            lookAtClipboard(offerChip = true)
        } else if (!packNoticeSameField || !clipFieldAllowed()) {
            lookAtClipboard(offerChip = false)
        }
        when {
            restart && clipOffer != null && !clipAllowedHere() -> hideClip() // a restart that made the field private: the chip goes
            restart && clipOffer != null -> clipEdits = logic.edits
        }
        showClip()
        commitHeld()
        updateKeepScreenOn()
        if (!restart) offerPackNotice() // after commitHeld: words offered or a notice about them keep the strip's line
        // a restart that changed the field (a password manager's fill, then its password box; a number field): the notice only
        // where it could have come
        else if (packNoticeFor != null && (!packNoticeSameField || profile.isPassword || profile.layer != LayerKind.LETTERS)) hidePackNotice()
        if (subtypeCheckDue) {
            subtypeCheckDue = false
            mainHandler.removeCallbacks(subtypeCheck)
            mainHandler.postDelayed(subtypeCheck, SUBTYPE_CHECK_DELAY_MS)
        }
    }

    // ---- Kaon's language and Android's subtype for it (docs/MULTILANGUAGE.md, "Kaon's language and Android's") ----

    /**
     * True until the keyboard is shown again after it was made or hidden: the first field it is shown in then checks Android's
     * subtype once ([subtypeCheck]). Android picks a subtype of its own for a keyboard selected again after another one (the
     * phone's language, say) and does not tell the keyboard, so it can be out of step with the language on the keyboard.
     */
    private var subtypeCheckDue = true

    /** When Android last passed on a subtype change ([onCurrentInputMethodSubtypeChanged]), uptime ms. */
    private var subtypeChangedAt = Long.MIN_VALUE / 2

    /**
     * Once the field has settled after the keyboard was shown again: if Android's subtype is not the language on the keyboard,
     * Android is told the keyboard's ([announceLanguage]), which is the user's choice (the globe key, the settings, or Android's
     * own picker whose change Android passed on). A change Android passes on meanwhile (a pick in its picker) is taken as it
     * always was, and then nothing is told. One look at the subtype per showing, no timer kept.
     */
    private val subtypeCheck = Runnable {
        if (destroyed || !inputViewStarted) return@Runnable
        // telling Android a subtype of this keyboard also selects it: never while Kaon hands the lock screen to another
        // keyboard, nor once another keyboard has been selected meanwhile
        if (steppingAside || !selectedNow()) return@Runnable
        if (SystemClock.uptimeMillis() - subtypeChangedAt < SUBTYPE_CHECK_DELAY_MS) return@Runnable
        announceLanguage(session.languageId, echoWindow = false)
    }

    /** Kaon is the keyboard Android has selected now (its secure setting, readable before the first unlock too). */
    private fun selectedNow(): Boolean = orElse(false) {
        val current = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
        current?.let { android.content.ComponentName.unflattenFromString(it)?.packageName } == packageName
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        configRestartPending = false
        carriedShift = null
        inputViewStarted = false
        InputViewEvents.note("finish finishingInput=$finishingInput", started = false)
        hidePackNotice()
        if (finishingInput) {
            interruptDictation()
            heldInputEnded() // this input is over: its words are never written by themselves elsewhere
            translateBar.close()
            writingPanel.close()
        }
        updateKeepScreenOn() // the screen is not kept on for a keyboard that is not on screen
        // a key still held is abandoned once this message is done, unless the same field starts again in it: an app that
        // gives its field a new connection (the system finishes the input and starts it again in one go, the keyboard staying
        // on screen) must not swallow the key the user is holding, such as a comma held for its popup
        endedField = lastEditorInfo?.let { EndedField(it.imeOptions, it.hintText?.toString(), it.label?.toString(), lastSelStart, lastSelEnd) }
        keyboardView?.holdTouches()
        mainHandler.removeCallbacks(cancelHeldKeys)
        mainHandler.post(cancelHeldKeys)
        heldKeysPending = true
        swipe.invalidate()
        logic.finishInput()
        touch.onInputFinished()
        stats.flush()
        refreshUndo() // nothing to undo once the field is gone
        if (finishingInput) hideClip()
        if (chipsDeclared) autofill.clear() // the chips belong to the field; the next field's come with its own answer
        super.onFinishInputView(finishingInput)
    }

    // ---- autofill chips (Android 11+): the system asks how they should look, then hands them over; see InlineAutofill ----

    /**
     * Android asks this when a field the autofill service can fill starts input here (before [onStartInput] of that field), and
     * the service's own list under the field waits for the answer (no time limit for it was found in Android's code: while this
     * main thread is busy, the list waits). So it is answered first thing, with no other work: no (null,
     * the service's list) when the setting is off, for a field without a text editor (TYPE_NULL: a spinner, a custom view; no
     * keys, so nowhere for chips), on Android 11 for prose and search boxes ([ChipField.ONCE_TYPED]: chips there wait for
     * typing, which needs the filtered answers of Android 12 and later; Android 11 keeps the service's list, as before), and
     * with TalkBack on below Android 14 (from 14 Android itself keeps the list for TalkBack, as method.xml does not declare
     * touch exploration); see [ChipField]. A password field gets chips like the rest of its login form: one autofill session
     * covers the whole form. In prose chips are asked for, but shown only once something is typed ([chipsWait]). The chips'
     * colours come from the theme the
     * keyboard shows, or, before its views are made (the first field after the service starts), from the theme settings:
     * colours only, no view is made here.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (!chipsDeclared || !prefs.inlineAutofill) return null
        val info = currentInputEditorInfo ?: return null
        when (ChipField.of(info.inputType, info.imeOptions)) {
            ChipField.NONE -> return null
            ChipField.ONCE_TYPED -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            ChipField.AT_ONCE -> Unit
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && touchExploring()) return null
        return autofill.request(uiExtras, true, chipTheme(), java.util.Locale.forLanguageTag(session.language().locale))
    }

    /**
     * The theme for the chips: the one on the keys, or, before any view has been themed, the one the settings name, resolved
     * when the service starts and again when a setting or the configuration changes ([applySettings]), never on the request.
     */
    internal fun chipTheme(): KeyboardTheme = theme ?: chipThemeCache ?: SystemPalette.resolve(this, prefs).also { chipThemeCache = it }

    /** [chipTheme] while the keyboard has no views yet. */
    private var chipThemeCache: KeyboardTheme? = null

    private fun touchExploring(): Boolean =
        (getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true

    /**
     * Whether the autofill chips step aside for the word being typed: only when the bar is shown and holds what they would hide.
     * In prose ([ChipField.isProse]: a multi-line field, or one marked as a message or a subject) that is the word's
     * auto-correction or the user's shortcut, and once aside the chips stay
     * aside until the word is done or gets shorter, so they do not come and go as its correction does letter by letter, nor when the bar
     * is asked again for the same word (a refresh when something read in the background comes in, at any moment); a deletion
     * checks again. In any other single-line field (often a login's
     * username, which may auto-correct and never gets a space) only while the word itself is one of the user's shortcuts: a
     * correction never hides the password manager's chips there, and typing on past a short shortcut ("me", then "meghan")
     * brings them back. No allocation: this runs on every key.
     */
    private fun chipsStepAside(candidates: List<Candidate>): Boolean {
        val length = logic.composingLength
        val shorter = length < asideLength
        asideLength = 0
        if (!logic.config.suggestions || length == 0) return false
        val prose = ChipField.isProse(profile.inputType)
        for (i in candidates.indices) {
            val c = candidates[i]
            if (c.kind == CandidateKind.SHORTCUT || (prose && c.autoCorrect)) {
                asideLength = length
                return true
            }
        }
        if (prose && autofill.stepAside && !shorter) {
            asideLength = length
            return true
        }
        return false
    }

    /** The length of the word being typed when the chips last stood aside for it, or were asked again (0: they are not aside). */
    private var asideLength = 0

    /**
     * Whether the autofill chips wait for typing ([InlineAutofill.waitForTyping]): in prose and search boxes
     * ([ChipField.ONCE_TYPED]) until the keyboard has edited this field since it was opened and the field holds text before the
     * caret, and again whenever there is none. Asks the field nothing: the word being typed, the caret this keyboard expects
     * after its own edits, or the field's last selection report; where none of these is known (the field never said where its
     * caret is), the chips wait. Checked before each answer is taken, so the answer to a letter just typed is shown.
     */
    private fun chipsWait(): Boolean =
        chipField == ChipField.ONCE_TYPED &&
            !(logic.edits != chipEditsAtStart && logic.textBeforeCaret(maxOf(lastSelStart, lastSelEnd)))

    /** Applies [chipsWait]; the text's stamp ([InputLogic.textEdits]) lets chips hidden by a caret moved to the start come back. */
    private fun chipGate() = autofill.gate(chipsWait(), logic.textEdits)

    /** What the current field is, for the autofill chips (from its input type and action, when it started). */
    private var chipField = ChipField.AT_ONCE

    /** [InputLogic.edits] when the current field was opened (kept across a restart of the same field). */
    private var chipEditsAtStart = 0L

    /** The hint and name of the current field, which tell apart a web page's text boxes that share one view and kind. */
    private var lastChipName: String? = null

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (!chipsDeclared) return false
        chipGate()
        return autofill.onResponse(response)
    }

    /**
     * The editor's app let go of the keyboard, or another keyboard was selected: Android does that without hiding the keyboard's
     * window when the switch is quick (E2E, back from another keyboard with Android's subtype reset and nothing told). The next
     * field shown checks Android's subtype once, as after a hidden window ([subtypeCheck]).
     */
    override fun onUnbindInput() {
        super.onUnbindInput()
        subtypeCheckDue = true
        InputViewEvents.state { "input unbound" }
    }

    /** A new app's editor (or this keyboard selected again) binds to the keyboard: as [onUnbindInput]. */
    override fun onBindInput() {
        super.onBindInput()
        subtypeCheckDue = true
        InputViewEvents.state { "input bound" }
    }

    override fun onWindowHidden() {
        InputViewEvents.note("window hidden", started = false)
        subtypeCheckDue = true // another keyboard may be used next, and Android may pick a subtype of its own for this one
        mainHandler.removeCallbacks(subtypeCheck)
        configRestartPending = false
        carriedShift = null
        inputViewStarted = false
        // the keyboard is gone: the swipe model and lexicon are freed after a short grace period (one timer, no polling), what
        // was learned is saved and the dictionary freed
        keyboardView?.cancelTouches()
        // never record while the keyboard is not on screen (what was heard may still be written, see interruptDictation)
        interruptDictation()
        updateKeepScreenOn()
        translateBar.release() // nor any text in the translation bar; the translation service is let go
        writingPanel.release() // nor in the writing panel; the writing service is let go and its model closed
        hideClip() // the copied text is not kept while the keyboard is hidden
        closeClipboardPanel()
        endClipVisit() // the clipboard history: this visit's clips are sealed now, or dropped
        clipHistory?.release(clipKeepMs()) // and no clip stays in memory (expired ones leave the file)
        editing.hidden() // nor the undo history
        swipe.hide()
        // what was learned is saved; the dictionary and the learned words stay in memory (showing the keyboard again would
        // otherwise read them again) until the system says it needs the memory, see onTrimMemory
        provider.onHidden()
        touchStore?.saveInBackground()
        personalStore?.saveInBackground()
        stats.flush()
        // the emoji data (names, search, suggestion words) is freed after a short grace period, one timer and no polling
        mainHandler.removeCallbacks(releaseEmoji)
        mainHandler.postDelayed(releaseEmoji, EMOJI_GRACE_MS)
        super.onWindowHidden()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // not while the keyboard is on screen: dropping them then would only make the next key wait for a reload
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !inputViewStarted) {
            provider.release()
            PredictionPacks.release()
            personalStore?.release()
            logic.releaseFlickWords()
            emoji.release()
            stickerThumbs.clear()
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        lastSelStart = newSelStart
        lastSelEnd = newSelEnd
        logic.onSelectionUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (chipsDeclared) chipGate() // emptied by the app (sent) or by the user: the chips wait again
        editing.onSelection(newSelStart, newSelEnd)
        translateBar.fieldChanged()
        writingPanel.fieldChanged()
        refreshUndo()
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val id = newSubtype.getExtraValueOf(SUBTYPE_LAYOUT_KEY)
        subtypeChangedAt = SystemClock.uptimeMillis()
        InputViewEvents.state {
            "system subtype $id (language ${session.languageId}, ${SystemClock.uptimeMillis() - announcedAt} ms after the last announce, input view started: $inputViewStarted)"
        }
        if (id.isEmpty() || id == session.languageId) return
        // a custom layout is announced as its base layout's subtype (it has none of its own): that is not a change of language
        if (id == CustomLayoutIds.baseOf(session.languageId)) return
        // the system answering an earlier request of ours (see [announceLanguage]) with a language we have already left
        if (SystemClock.uptimeMillis() - announcedAt < ANNOUNCE_WINDOW_MS) return
        // a layout of a language added after 0.1.30 that the user has not switched on: the system chose it, not the user
        if (!AddedLayouts.followsSubtype(id, prefs.enabledLayouts)) return
        setLanguage(id, announce = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // only a keyboard that is on screen is started again by the system; a hidden one is simply shown later as a new field
        configRestartPending = inputViewStarted
        // the system makes a new window now; a keyboard on screen gets its views from onCreateInputView at once (which clears
        // this), a hidden one when it is shown next
        viewsStale = true
        super.onConfigurationChanged(newConfig)
        applySettings(animateTheme = true)
    }

    // ---- settings ----

    private fun applySettings(animateTheme: Boolean) {
        val kv = keyboardView ?: run {
            // no views yet: only the chips' colours for the first field follow the settings (see chipTheme)
            if (chipsDeclared) chipThemeCache = SystemPalette.resolve(this, prefs)
            return
        }
        val light = Comfort.lightNow(prefs, kv.feedback) { mainHandler.post(applyRunnable) }
        kv.keyPreviewEnabled = prefs.keyPreview && !profile.isPassword && !light
        kv.lightMode = light
        // "Show a stop button while dictating" (off: the mic key and the strip's mic of 0.1.32)
        val stopButton = prefs.voiceStopButton
        kv.micStopGlyph = stopButton
        strip?.let {
            it.stopButton = stopButton
            it.lightMode = light
        }
        // "Keep what I said if dictation is interrupted" switched off meanwhile: nothing heard is kept any more
        if ((held != null || heldNoticePending != 0 || heldNoticeShown != 0) && !prefs.voiceKeepInterrupted) {
            forgetHeld()
            heldNoticePending = 0
            heldNoticeShown = 0
            mainHandler.removeCallbacks(heldNoticeOver)
            dictation.dropBackground()
            renderDictation(dictation.ui)
        }
        updateKeepScreenOn()
        kv.labelSizePercent = prefs.keyLabelSize
        panel?.labelSizePercent = prefs.keyLabelSize
        kv.longPressDelayMs = prefs.longPressDelayMs.toLong()
        kv.fasterBackspace = prefs.fasterBackspace
        // the floating keyboard (off by default): its own place and keys' height; one-handed mode and the split keyboard wait
        // until it docks again (their settings are kept as they are)
        val floating = prefs.floatingKeyboard
        applyFloating(floating)
        kv.heightPercent = if (floating) {
            floatFrame?.place?.heightPercent ?: FloatingKeyboard.defaultHeightPercent(prefs.keyHeightPercent)
        } else {
            prefs.keyHeightPercent
        }
        kv.oneHanded = when {
            floating -> OneHandedMode.OFF
            !prefs.oneHanded -> OneHandedMode.OFF
            prefs.oneHandedRight -> OneHandedMode.RIGHT
            else -> OneHandedMode.LEFT
        }
        container?.let {
            it.widthMode = BigScreenWidth.fromId(prefs.bigScreenWidth)
            it.oneHanded = kv.oneHanded
            it.splitMode = SplitMode.fromId(prefs.splitKeyboard)
            it.floating = floating
        }
        // the editing keys follow the keyboard's shape (one-handed switched from their own toolbar while they are open)
        editPanel?.takeIf { it.visibility == View.VISIBLE }?.requestLayout()
        kv.splitRepeatMiddle = prefs.splitRepeatMiddle
        kv.splitGap = SplitGap.fromId(prefs.splitGap)
        swallow { kv.feedback.refreshSystemSettings() }
        kv.feedback.haptics = prefs.haptics && !light
        // holding a suggestion buzzed as the system says in 0.1.13, whatever "Vibrate on key press" is: still so, except when light
        strip?.longPressHaptics = !light
        kv.feedback.strength = prefs.vibrationStrength
        kv.feedback.sound = prefs.sound && !light
        kv.feedback.volume = prefs.soundVolume

        val c = logic.config
        val flickWasWanted = c.flickWords && c.suggestions
        c.autoCapitalise = prefs.autoCapitalise
        c.autoCorrect = prefs.autoCorrect
        c.carefulCorrection = prefs.carefulCorrection
        c.spatialCorrection = prefs.spatialCorrection
        c.strongCorrection = prefs.strongCorrection
        c.hurriedCorrection = prefs.hurriedCorrection
        c.chatShorthand = prefs.chatShorthand
        c.learnCorrections = prefs.learnCorrections
        c.mixLanguages = prefs.mixLanguages
        c.fixApostrophes = prefs.fixApostrophes
        c.fixApostrophesSwipe = prefs.fixApostrophesSwipe
        c.twinsBySentence = prefs.itsBySentence
        c.pairsBySentence = prefs.pairsBySentence
        c.pairsDeFr = prefs.pairsDeFr
        c.pairsWordAfter = prefs.pairsWordAfter
        c.lightGrammar = prefs.lightGrammar
        c.translitSpace = prefs.translitSpace
        c.translitSwipe = prefs.translitSwipe
        c.swipeElisions = prefs.swipeElisions
        c.vietnameseTelex = prefs.vietnameseTelex
        c.zhShortcuts = prefs.zhShortcuts
        c.cjkLearn = prefs.cjkLearn
        c.suggestions = prefs.suggestions
        c.doubleSpacePeriod = prefs.doubleSpacePeriod
        c.smartPunctuation = prefs.smartPunctuation
        c.incognitoForce = prefs.incognitoForce
        editing.settingsChanged() // the undo history stops where it is no longer wanted (incognito, no Undo on the toolbar)
        personal?.enabled = prefs.learnPersonal
        logic.shortcuts?.let {
            it.enabled = prefs.textShortcuts
            it.expandOnSpace = prefs.shortcutsOnSpace
        }
        if (chipsDeclared && !prefs.inlineAutofill) autofill.clear()
        // emoji suggested for what is typed: needs suggestions on, and is told nothing in password, incognito and similar fields (see InputLogic)
        c.emojiContext = prefs.suggestEmoji && prefs.suggestions
        emoji.suggestEnabled = c.emojiContext
        emoji.fewerSuggestions = prefs.fewerEmoji
        emoji.localNames = prefs.emojiLocalSearch
        emoji.kaomojiTab = prefs.kaomojiTab
        // "Learn how you type": taps are kept only where words are learned, never in a password field
        touch.enabled = prefs.learnTouch
        touch.recording = prefs.learnTouch && profile.composing && !profile.isPassword && !profile.noSuggestions && !logic.incognito
        // "Learn where you swipe": learned only where words are learned, like the taps (its own switch)
        touch.swipeLearning = prefs.swipeLearnOffset
        touch.swipeRecording = prefs.swipeLearnOffset && profile.composing && !profile.isPassword && !profile.noSuggestions && !logic.incognito
        provider.onLearnNames(prefs.learnNames)
        provider.onLearnTouch(prefs.learnTouch)
        provider.onNextWordData(prefs.nextWordLanguageData)

        // gestures: the user's switches combined with what this field allows (no predicted words where nothing may be shown or learned)
        val gc = GestureConfig.from(prefs, profile)
        c.flickWords = gc.predictsWords
        logic.flickPredictor?.setFillEveryKey(prefs.gestureFlickFillEveryKey)
        logic.flickPredictor?.setNextWordData(prefs.nextWordLanguageData)
        // switched on while a field is open: the hints need the engine, which is otherwise only prepared when a field starts
        if (inputViewStarted && !flickWasWanted && c.flickWords && c.suggestions) logic.prepareFlickWords(session.languageId)
        kv.flickHintsVisible = gc.hints
        // the digits in the corners of the top row: drawn or not, a swipe down and a long press type them all the same
        kv.digitHintsVisible = prefs.topRowNumberHints
        gestures?.config = gc
        applySpaceBar(kv)

        val t = SystemPalette.resolve(this, prefs)
        if (t != theme) {
            theme = t
            kv.setTheme(t, animateTheme)
            // the column's background follows through kv.themeObserver, frame by frame with the fade (set once here, a fade
            // from a plain theme to a backdrop would replace the backdrop by the fading colour and prepare it a second time)
            applyWindowNavigation(t)
        }
        if (session.numberRow != prefs.numberRow) {
            session.numberRow = prefs.numberRow
            refreshLayout()
        }
        updateBottomRow()
        panel?.longPressDelayMs = prefs.longPressDelayMs.toLong()
        applyToolbar()
        logic.refresh()
        updateStrip()
        updateSwipe()
    }

    // ---- the floating keyboard (docs/BIG_SCREENS.md, "Floating keyboard") ----

    private fun landscapeNow(): Boolean = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /**
     * Floats the keyboard or docks it, as [want] says. Floating, the column (strip, keys, panels) moves into the panel of a
     * [FloatingKeyboardFrame], which becomes the input view, and the window is made to cover the screen; docked, the column
     * is the input view again, exactly as it was, and the window is given back its size. Nothing changes when it already is
     * as wanted, except that the panel follows the stored place (changed in the settings, or another orientation).
     */
    private fun applyFloating(want: Boolean) {
        val column = container ?: return
        if (want) {
            val f = floatFrame ?: FloatingKeyboardFrame(this).also {
                it.listener = FloatListener()
                floatFrame = it
                floatPlaceText = null
            }
            f.keyHeightPercent = prefs.keyHeightPercent
            // read again only when the stored places or the orientation changed (not on every field)
            val landscape = landscapeNow()
            val stored = prefs.floatingPlace
            if (f.landscape != landscape || stored != floatPlaceText) {
                f.landscape = landscape
                f.place = FloatPlaces.parse(stored).of(landscape)
                floatPlaceText = stored
            }
            if (!floatingApplied) {
                f.attachColumn(column)
                floatingApplied = true
                if (!creatingInputView && !viewsStale) setInputView(f)
                theme?.let(::applyBackdrop)
                theme?.let(::applyWindowNavigation)
                ViewCompat.requestApplyInsets(f)
            }
        } else if (floatingApplied) {
            floatFrame?.detachColumn(column)
            floatingApplied = false
            if (!creatingInputView && !viewsStale) setInputView(column)
            theme?.let(::applyBackdrop)
            theme?.let(::applyWindowNavigation)
            ViewCompat.requestApplyInsets(column)
        }
        configureFloatingWindow(want)
    }

    /**
     * The window covers the whole screen while the keyboard floats (the panel can be anywhere), and the input area fills it;
     * docked, both get back the size they had (the window wraps the keys, as [onConfigureWindow] makes it). A window that
     * never floated is never touched.
     */
    private fun configureFloatingWindow(on: Boolean) {
        val w = window?.window
        val area = w?.findViewById<View>(android.R.id.inputArea)
        // already so; floating, also for the same input area (after a configuration change the system makes a new one)
        if (on == windowFloating && (!on || area === floatArea)) return
        windowFloating = on
        swallow {
            if (w == null) return@swallow
            val lp = area?.layoutParams
            if (on) {
                if (area != null && lp != null) {
                    // the height this area had of its own, given back to it when the keyboard docks
                    if (area !== floatArea) inputAreaHeight = lp.height
                    floatArea = area
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                    area.layoutParams = lp
                }
            } else {
                // only the area that was changed is given back its height (a new one has its own)
                if (area != null && lp != null && area === floatArea) {
                    lp.height = inputAreaHeight ?: ViewGroup.LayoutParams.WRAP_CONTENT
                    area.layoutParams = lp
                }
                floatArea = null
                inputAreaHeight = null
            }
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, if (on) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        // the system sizes the window to the keys again when it is shown: floating, it keeps covering the screen
        if (windowFloating) win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    /**
     * Docked: as the system computes it (the window's top is the keyboard's). Floating: the app below keeps the whole screen
     * (the content and visible insets are at the bottom of the window), and only the panel takes touches, so a tap beside it
     * reaches the app.
     */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val f = floatFrame
        // a frame not on screen (hidden, or left behind with old views) leaves no rectangle that would take the app's touches
        if (!floatingApplied || f == null || !f.isShown || f.width <= 0 || f.height <= 0 || f.panel.width <= 0) return
        f.getLocationInWindow(insetLoc)
        val bottom = insetLoc[1] + f.height
        outInsets.contentTopInsets = bottom
        outInsets.visibleTopInsets = bottom
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        f.panelBounds(insetRect)
        insetRect.offset(insetLoc[0], insetLoc[1])
        outInsets.touchableRegion.set(insetRect)
    }

    /** The keyboard's background: on the column docked (as before), on the floating panel while it floats. */
    private fun applyBackdrop(t: KeyboardTheme) {
        val column = container ?: return
        val f = floatFrame
        if (floatingApplied && f != null) {
            f.setTheme(t)
            if (column.background != null) column.background = null
            BackdropDrawable.applyTo(f.panel, t)
        } else {
            // docked: the panel lets go of its background (a photo would otherwise be held twice)
            f?.panel?.takeIf { it.background != null }?.background = null
            BackdropDrawable.applyTo(column, t)
        }
    }

    private inner class FloatListener : FloatingKeyboardFrame.Listener {
        override fun onPlaceChanged(place: FloatPlace) {
            val landscape = floatFrame?.landscape ?: landscapeNow()
            val text = prefs.floatingPlaces.with(landscape, place).format()
            floatPlaceText = text
            prefs.floatingPlace = text
        }

        override fun onHeightPercent(percent: Int) {
            keyboardView?.heightPercent = percent
        }

        override fun onDock() {
            prefs.floatingKeyboard = false
        }

        override fun keysHeightPx(): Int = keyboardView?.height ?: 0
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
     * The navigation bar's colour (before Android 15) and icons under the keyboard: the keyboard's own while it is docked, as
     * before; while it floats the bar is under the app, so the window's own are given back (as they were before the keyboard
     * first set its own).
     */
    private fun applyWindowNavigation(t: KeyboardTheme) {
        val w = window?.window
        if (!floatingApplied) {
            swallow {
                if (w != null) {
                    if (ownLightNavigationBars == null) ownLightNavigationBars = WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars
                    @Suppress("DEPRECATION")
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        if (ownNavigationBarColor == null) ownNavigationBarColor = w.navigationBarColor
                        w.navigationBarColor = t.navigationBarColor
                    }
                }
            }
            applyNavigationBarAppearance(t)
            return
        }
        swallow {
            if (w == null) return@swallow
            ownLightNavigationBars?.let { WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = it }
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) ownNavigationBarColor?.let { w.navigationBarColor = it }
        }
    }

    /**
     * Swipe typing is on when the preference says so and the field is plain text: not a password, email, URL or number
     * field. Incognito fields still swipe; the typed words are simply not learned ([InputLogic] checks that).
     */
    private fun updateSwipe() {
        swipe.allowed = prefs.swipeTyping && profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT &&
            emoji.mode == EmojiController.Mode.CLOSED && !io.github.namanwtf.kaon.ime.cjk.Cjk.isLayout(session.languageId) // no swipe words for CJK
        swipe.languageId = session.languageId
        // the lighter keyboard draws no bubbles and saves work: no word decoded while the finger moves either
        swipe.previewEnabled = prefs.swipePreview && keyboardView?.lightMode != true
        // what was learned is not used where nothing may be learned (incognito, incognito forced, no personalised learning)
        swipe.contextAllowed = prefs.swipeContext && !logic.incognito && !profile.noSuggestions
        swipe.classicMatching = !prefs.swipeSharper
        swipe.shortWords = prefs.swipeShortWords
        swipe.longWords = prefs.swipeLongWords
        swipe.rerank = prefs.swipeWordChoice
        swipe.everyKey = prefs.swipeIndicKeys
        swipeOffsets?.enabled = prefs.swipeLearnOffset
        // the setting alone (a panel over the letters keeps what is held), if it was turned on in this install
        swipeRecorder?.let { it.enabled = recordingOn(SwipeRecordStore.get(this)) }
        logic.keepSwipeContext = swipe.allowed && swipe.contextAllowed // with swipe typing off, no work per key for it
    }

    /**
     * "Record my swipes" is on, and was turned on in this install ([SwipeRecordStore.recordingOn]): a setting that came with a
     * device transfer, a restore or cleared data counts as off and is turned off. Only after the first unlock.
     */
    private fun recordingOn(store: SwipeRecordStore): Boolean = store.recordingOn(prefs.swipeRecord) { prefs.swipeRecord = false }

    private fun refreshLayout() {
        val kv = keyboardView ?: return
        kv.setLayout(session.current())
        InputViewEvents.shown(session.languageId)
        applySpaceBar(kv)
    }

    /** The other languages' names the space bar shows: what the provider mixes, in a field where it is asked at all. */
    private var shownPartners: List<String> = emptyList()

    private fun spaceBarPartners(usable: List<KeyboardLayout> = usableLanguages()): List<String> {
        // the provider mixes wherever it is asked: for the bar or for auto-correct (where the field allows it), not in a password
        // or no-suggestion field
        val asked = prefs.suggestions || (prefs.autoCorrect && profile.autoCorrect)
        if (!prefs.mixLanguages || !asked || !profile.composing || profile.isPassword || profile.noSuggestions) {
            return emptyList()
        }
        val current = session.language()
        // a layout of the user's own is named by its base layout's language
        return provider.mixPartners(current.id).mapNotNull { l -> usable.firstOrNull { KdicDictionaries.languageOf(it.id) == l }?.let { baseName(it.id) ?: it.name } }
    }

    /** The name of the built-in layout a layout of the user's own was made from; null for a built-in layout. */
    private fun baseName(id: String): String? =
        if (CustomLayoutIds.isCustom(id)) repo.getOrNull(CustomLayoutIds.baseOf(id))?.name else null

    /** The language's own name on the space bar, the layout only when two enabled layouts share a language,. */
    private fun applySpaceBar(kv: KeyboardView) {
        val current = session.language()
        if (!session.languageKey) {
            // one language: nothing to tell apart, so the space bar stays plain (as on other keyboards)
            kv.setSpaceBar("", "", "")
            return
        }
        if (prefs.spaceBarFullName) {
            // the older look: the layout's whole name ("English (QWERTY)")
            kv.setSpaceBar(current.name, "", current.name)
            return
        }
        val usable = usableLanguages()
        val base = SpaceBarText.of(current, usable) { repo.getOrNull(it)?.name }
        // several languages typed at once: their names after the layout's ("English · Hinglish")
        val partners = spaceBarPartners(usable)
        shownPartners = partners
        val text = SpaceBarText.mixed(base, partners)
        var description = if (text.layoutName.isEmpty()) text.language else getString(R.string.key_layout_description, text.language, text.layoutName)
        if (text !== base) description = getString(R.string.key_mixed_description, description, partners.joinToString(", ") { SpaceBarText.languageOf(it) })
        kv.setSpaceBar(text.language, text.variant, description)
    }

    private fun updateStrip() {
        val sv = strip ?: return
        sv.incognito = logic.incognito
        val show = (prefs.suggestions && profile.composing) || (logic.incognito && profile.layer == LayerKind.LETTERS) ||
            dictation.ui.phase != DictationPhase.IDLE || toolbarApplied || undoShown || emoji.mode == EmojiController.Mode.SEARCH ||
            sv.micShown || sv.clipLabel != null || personalShown || (chipsDeclared && autofill.shown) || packNoticeFor != null
        // INVISIBLE, not GONE: the keyboard keeps one height from field to field (an address bar, a password field and a text
        // box would otherwise differ by a strip and make the app behind it re-layout), and a preview over a top-row key
        // has the strip's space to rise into
        if ((sv.visibility == View.VISIBLE) != show) InputViewEvents.state { "bar ${if (show) "shown" else "hidden"}" }
        sv.visibility = if (show) View.VISIBLE else View.INVISIBLE
    }

    private fun applyLanguageToLogic() {
        logic.languageId = session.languageId
        logic.enabledLanguages = prefs.enabledLayouts
        logic.locale = session.language().locale
        logic.rtl = session.language().rtl
        strip?.rtl = logic.rtl
    }

    /**
     * The language changed inside the app (globe key, settings screen, reset). [announce] tells the system which subtype is
     * now in use, so that its keyboard switcher, the picker and what it re-announces after another keyboard was used all
     * agree with what the user sees; false when the system itself just told us (the long-press picker).
     */
    private fun setLanguage(id: String, announce: Boolean = true) {
        session.setLanguage(id)
        prefs.currentLayout = session.languageId
        storedLanguageSeen = prefs.currentLayout
        if (inputViewStarted) Comfort.languageChosen(prefs, { appLanguages }, lastEditorInfo?.packageName, packageName, profile, session.languageId)
        if (announce) announceLanguage(session.languageId)
        applyLanguageToLogic()
        emoji.languageChanged()
        val ic = currentInputConnection
        // the same field goes on: a half-typed personal detail is not counted as a use (only leaving the field or its action is)
        // the undo history goes on too: the field, and where its caret is, are the same
        logic.startInput(
            editing.wrap(ic?.let { InputConnectionEditor(it, currentInputEditorInfo?.inputType ?: 0) }, profile, sameField = true, samePosition = true),
            profile,
            sameField = true,
        )
        keyboardView?.resetShift()
        refreshLayout()
        applyToolbar()
        logic.refresh()
        swipe.invalidate()
        updateSwipe()
        swipe.warmUp()
        offerPackNotice()
    }

    /** A new field of an app whose language is remembered: only the state changes here, the field's start does the rest. */
    private fun openInAppLanguage(id: String) {
        session.setLanguage(id)
        // the keyboard's own switch: not the language it opens in before the next unlock (BeforeUnlock keeps the user's choice)
        BeforeUnlock.automatic { prefs.currentLayout = session.languageId }
        announceLanguage(session.languageId)
        emoji.languageChanged()
    }

    // opened the first time "Remember the language for each app" is used: never while it is off. Never kept when made before
    // the first unlock (a release build would get a file in memory there), and let go when the keyboard is built again
    private var appLanguagesMade: AppLanguages? = null
    private val appLanguages: AppLanguages
        get() = appLanguagesMade ?: AppLanguages.from(this).also { if (AppStorage.isUnlocked(this)) appLanguagesMade = it }

    /**
     * The stored language ([KaonPrefs.currentLayout]) as the keyboard last read it: when it was built, from the settings'
     * listener, or as it stored it itself. A field start where the stored language is another one ([followMissedLanguage]) means
     * a change the keyboard did not hear of (stored while the keyboard was being made again: Android makes it anew when it is
     * selected again, and the settings' listener is added only at the end of [build]). The language an app opens in ("Remember
     * the language for each app") is never stored, so it is left alone.
     */
    private var storedLanguageSeen: String? = null

    /** At each field start (see [storedLanguageSeen]): only the state changes, the field's start does the rest. */
    private fun followMissedLanguage() {
        val stored = prefs.currentLayout
        if (stored == storedLanguageSeen) return
        InputViewEvents.state { "the stored language $stored was not heard of (last read $storedLanguageSeen, on the keyboard ${session.languageId})" }
        storedLanguageSeen = stored
        if (stored == session.languageId) return
        session.setLanguage(stored)
        announceLanguage(session.languageId)
        emoji.languageChanged()
    }

    /** The language the settings app stored is not the one on the keyboard (any more): switch to it. */
    private fun followStoredLanguage() {
        val id = prefs.currentLayout
        storedLanguageSeen = id
        if (inputViewStarted) {
            setLanguage(id)
            return
        }
        // no field is being edited: only the state changes, nothing is read from or written to an editor
        session.setLanguage(id)
        if (prefs.currentLayout != session.languageId) prefs.currentLayout = session.languageId
        announceLanguage(session.languageId) // so that a stale system subtype cannot switch the language back later
        applyLanguageToLogic()
        emoji.languageChanged()
        refreshLayout()
        updateSwipe()
    }

    /**
     * Tells the system that this keyboard's current subtype is the one of [layoutId] (API 28+, through the keyboard's own
     * subtype list; any failure is ignored, the keyboard then simply works as before). The system answers with
     * [onCurrentInputMethodSubtypeChanged]; answers arriving shortly after are not taken for a choice of the user.
     */
    private fun announceLanguage(layoutId: String, echoWindow: Boolean = true) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        // [subtypeCheck] tells Android the language the keyboard already shows: its answer is that language, nothing to wait out,
        // and a pick in Android's picker right after is taken at once
        if (echoWindow) announcedAt = SystemClock.uptimeMillis()
        swallow {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@swallow
            // a custom layout has no subtype of its own: its base layout's stands for it
            val subtypeId = CustomLayoutIds.baseOf(layoutId)
            if (imm.currentInputMethodSubtype?.getExtraValueOf(SUBTYPE_LAYOUT_KEY) == subtypeId) {
                InputViewEvents.state { "announce $subtypeId: already the system's" }
                return@swallow
            }
            val own = imm.inputMethodList.firstOrNull { it.packageName == packageName } ?: return@swallow
            for (i in 0 until own.subtypeCount) {
                val subtype = own.getSubtypeAt(i)
                if (subtype.getExtraValueOf(SUBTYPE_LAYOUT_KEY) == subtypeId) {
                    switchSubtype(own.id, subtype)
                    InputViewEvents.state { "announce $subtypeId: asked, the system now says ${systemSubtypeForLog()}" }
                    return@swallow
                }
            }
        }
    }

    private var announcedAt = Long.MIN_VALUE / 2

    /** Tells Android the keyboard's subtype (a test replaces it: Robolectric has no system to tell). */
    internal var switchSubtype: (String, InputMethodSubtype) -> Unit = { id, subtype ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) switchInputMethod(id, subtype)
    }

    // ---- dictation ----

    /**
     * Voice typing is offered when the user wants it, the field takes dictation and the phone can run the built-in engine
     * ([io.github.namanwtf.kaon.dictation.voiceOffered]); before it is set up, the first tap of the mic opens the setup. The
     * one condition for the mic key and the mic on the strip alike.
     */
    private fun voiceIsOffered(): Boolean = voiceOffered(prefs.voiceKey, profile.allowsDictation)

    /**
     * The bottom row and the strip's mic, from the settings and the field. Called when a field starts and when a setting changes.
     *
     *  - "Mic in the suggestion bar" (on by default) decides where the mic goes when voice typing is offered: at the end of the
     *    strip in fields dictation may write to, or as the mic key on the bottom row as before.
     *  - "Emoji key on the bottom row" (on by default): an emoji key on plain text letters pages. Both off is the 0.1.6 row.
     *  - The globe key and the language on the space bar only with two or more layouts (or when the user wants them anyway).
     *  - The comma's long-press: its own comma first (a plain hold still types it), then the settings, and what has no key of
     *    its own: the emoji panel, and the keyboard picker whenever the globe is hidden (even with the comma setting off, so
     *    that other keyboards can always be reached from the keys).
     */
    private fun updateBottomRow() {
        val voice = voiceIsOffered()
        if (voice) dictation.warmUp()
        val stripMic = prefs.stripMic
        strip?.micShown = stripMic && voice
        val languageKey = prefs.languageKeyShown(usableLanguages().size)
        val emojiKey = prefs.emojiKey
        val actions = buildList {
            if (prefs.commaSettings) {
                add(PopupActions.SETTINGS)
                if (!emojiKey && profile.variant == FieldVariant.TEXT && !profile.isPassword) add(PopupActions.EMOJI)
                // the clipboard history's panel, where it may be shown (off by default: the comma of 0.1.33)
                if (clipHistoryAllowedHere()) add(PopupActions.CLIPBOARD)
            }
            if (!languageKey) add(PopupActions.KEYBOARDS)
        }
        val want = voice && !stripMic
        if (session.voiceKey != want || session.emojiKey != emojiKey || session.languageKey != languageKey || session.commaActions != actions) {
            session.voiceKey = want
            session.emojiKey = emojiKey
            session.languageKey = languageKey
            session.commaActions = actions
            refreshLayout()
        }
    }

    /** The enabled layouts the keyboard can show (letters pages), as the space bar and the globe key count them. */
    private fun usableLanguages() = prefs.enabledLayouts.mapNotNull { repo.getOrNull(it) }.filter { it.isLetterPage }

    /** Shows the dictation on the mic key and on the strip. */
    private fun renderDictation(ui: DictationUi) {
        if (ui.phase == DictationPhase.CONNECTING) dictationPrivate = fieldPrivateForDictation()
        keyboardView?.setDictation(ui.phase, ui.problem)
        strip?.micPhase = ui.phase // drawn only with "Show a stop button while dictating"
        strip?.micActive = ui.phase == DictationPhase.CONNECTING || ui.phase == DictationPhase.LISTENING || ui.phase == DictationPhase.WORKING
        updateKeepScreenOn()
        val status = when (ui.phase) {
            DictationPhase.IDLE -> heldStatus() // nothing of 0.1.32: only with "Keep what I said if dictation is interrupted"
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
                    getString(DictationTexts.problem(problem)),
                    transcript = false,
                    actionLabel = DictationTexts.action(problem.action)?.let(::getString),
                )
            }
        }
        // a dictation's status takes the strip's line: the language pack notice is then over (it counts as seen)
        dictationStatusShown = status != null
        if (status != null) {
            packNoticeFor = null
            packNoticeStatus = null
        }
        strip?.setVoiceStatus(status ?: packNoticeStatus)
        updateStrip()
    }

    /** The pill on the strip: Kaon's own voice setup, the page the add-on is downloaded from, or the add-on's own setup screen. */
    private fun onVoiceAction() {
        packNoticeFor?.let { if (dictation.ui.phase == DictationPhase.IDLE) return openPackDownload(it) }
        if (dictation.ui.phase == DictationPhase.IDLE) return onHeldAction()
        val problem = dictation.ui.problem ?: return
        val intent = when (problem.action) {
            DictationAction.KAON_SETUP -> {
                // if Android refuses to open it, the message and its button stay on the strip
                if (VoiceSetupLauncher.open(this, problem)) dictation.dismissProblem()
                return
            }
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
        // also with "Detect the language": a phone with only voice packs dictates the layout's language (never sent to the add-on)
        override fun layoutLocale(): String? = session.language().locale.ifEmpty { null }
        override fun livePartials(): Boolean = prefs.voiceLiveText
        // "Show words as I speak": in the field, except in a private one (incognito, no suggestions), where they stay on the strip
        override fun previewInField(): Boolean = prefs.voiceLiveInText && !fieldPrivateForDictation()
        override fun preview(text: String) {
            if (text.isEmpty()) logic.endDictationPreview() else logic.showDictationPreview(text)
        }
        override fun insert(text: String, language: String?): Boolean = logic.insertDictation(text, language)
        override fun insertInterrupted(text: String, language: String?): Boolean = heldFinal(text, language)
        override fun onBackgroundChanged() = heldBackgroundChanged()
        override fun onChanged(ui: DictationUi) = renderDictation(ui)
        override fun onLevel(level: Float) {
            keyboardView?.setDictationLevel(level)
            strip?.setMicLevel(level) // its ring follows the voice only with "Show a stop button while dictating"
        }
        override fun openVoiceSetup(problem: DictationProblem): Boolean = VoiceSetupLauncher.open(this@KaonInputMethodService, problem)
        // "Hindi (Latin to Devanagari)" writes Devanagari: its voice typing is the Devanagari Hindi of hi-IN, not Hinglish's
        override fun style(): DictationStyle = session.language().let {
            hinglishVoice.style(it.locale, Transliteration.voiceScript(it.id, it.script), prefs.voiceHindiLatin, prefs.voiceAutoLanguage)
        }
    }

    // ---- dictating: the screen kept on, and what was heard kept when the dictation is interrupted ----

    /** The keyboard's window that has FLAG_KEEP_SCREEN_ON from us (see [updateKeepScreenOn]), or null. */
    private var screenKeptOnBy: Window? = null

    /** A dictation is busy and its [KEEP_SCREEN_MAX_MS] are counting (from its tap, once per dictation). */
    private var screenOnCounting = false

    /** The screen has been kept on for [KEEP_SCREEN_MAX_MS] in this dictation: not any longer. */
    private var screenOnCapped = false
    private val screenOnTooLong = Runnable {
        screenOnCapped = true
        updateKeepScreenOn()
    }

    /**
     * "Keep the screen on while dictating" (on by default): while a dictation starts, records or turns the speech into text, and
     * the keyboard is on screen, the keyboard's window has FLAG_KEEP_SCREEN_ON (a window flag, not a wake lock: Android drops it
     * with the window, and it keeps nothing awake once the screen is off), for [KEEP_SCREEN_MAX_MS] at most per dictation (a
     * keyboard hidden and shown again does not start the count again). Cleared at once when the dictation leaves those states,
     * the input view finishes or hides, and when the keyboard ends. Off: the flag is never touched, as in 0.1.32. Called on
     * every change of the dictation, the input view or the settings; cheap.
     */
    private fun updateKeepScreenOn() {
        val busy = !destroyed && dictation.ui.busy
        // the count runs only with the switch on: off, nothing at all is posted (the keyboard of 0.1.32)
        val counting = busy && prefs.voiceKeepScreenOn
        if (counting != screenOnCounting) {
            screenOnCounting = counting
            screenOnCapped = false
            mainHandler.removeCallbacks(screenOnTooLong)
            if (counting) mainHandler.postDelayed(screenOnTooLong, KEEP_SCREEN_MAX_MS)
        }
        val want = busy && inputViewStarted && !screenOnCapped && prefs.voiceKeepScreenOn
        val win = if (want) window?.window else null
        val was = screenKeptOnBy
        if (win === was) return
        was?.let { swallow { it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        win?.let { swallow { it.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        screenKeptOnBy = win
    }

    /** The three minutes of [KEEP_SCREEN_MAX_MS] are counting (tests: never with the switch off). */
    internal val countingScreenOn: Boolean get() = screenOnCounting

    /** The screen is kept on for this dictation now (tests). */
    internal val keepingScreenOn: Boolean get() = screenKeptOnBy != null

    /**
     * A dictation that was interrupted ("Keep what I said if dictation is interrupted") and where it was: the input connection
     * it was on ([connection]; let go of, and [connectionGone], once that input finished or the keyboard has edited since, when
     * it can no longer be written into by itself), the edits the keyboard had made by then ([edits], [InputLogic.edits]), the
     * selection ([selStart], [selEnd]), the app ([pkg]) and its user id ([uid], as Android gave it when that field started), and
     * whether its field was private ([sourcePrivate]: incognito by the app's flag or Kaon's switch, no suggestions, or one that
     * takes no dictation). [text]: its words, once they are text and were not written yet. Memory only.
     */
    private class HeldDictation(
        var connection: android.view.inputmethod.InputConnection?,
        val edits: Long,
        val selStart: Int,
        val selEnd: Int,
        val pkg: String?,
        val uid: Int?,
        val sourcePrivate: Boolean,
    ) {
        var connectionGone = false
        var text: String? = null
        var language: String? = null
    }

    private var held: HeldDictation? = null

    /** The field the running dictation started in was private ([fieldPrivateForDictation]), noted when it started. */
    private var dictationPrivate = false

    /** Incognito (the app's flag or Kaon's switch), no suggestions, or a field that takes no dictation. */
    private fun fieldPrivateForDictation(): Boolean = !profile.allowsDictation || !InputLogic.learnsIn(profile, prefs.incognitoForce)

    /** The user id of the app whose field the keyboard is in, read when that field's input view started; null: unknown. */
    private var lastBindingUid: Int? = null

    /** The offer on the strip was put away (by typing, or the screen going off); it comes back when a field starts. */
    private var heldOfferPutAway = false

    /** The edits when the offer was last shown: typing since puts it away. */
    private var heldOfferEdits = -1L

    /** The words shown in the offer now (they are announced once). */
    private var heldOfferShown: String? = null

    /** The mic was tapped while an interrupted dictation is still finishing: the strip asks whether to drop it or wait. */
    private var heldAsking = false

    /**
     * Words were dropped (after [HELD_KEEP_MS], or from a private field they could not go back into): the strip says so, with
     * [heldNoticeShown] (a string resource), the next time it is on screen. 0: nothing to say.
     */
    private var heldNoticePending = 0
    private var heldNoticeShown = 0
    private val heldNoticeOver = Runnable {
        heldNoticeShown = 0
        renderDictation(dictation.ui)
    }

    /** What was heard is not kept longer than [HELD_KEEP_MS]; words that were never written are said to be dropped. */
    private val heldTooLong = Runnable {
        val hadWords = held?.text != null
        forgetHeld()
        dictation.dropBackground()
        if (hadWords) noteHeldDropped(R.string.voice_held_expired)
        renderDictation(dictation.ui)
    }

    /**
     * The screen went off, the keyboard is hidden or the field is finishing while a dictation may be running. Off ("Keep what
     * I said if dictation is interrupted"): the dictation is cancelled, everything heard thrown away, as in 0.1.32. On: while it
     * records or turns speech into text, the microphone stops and the words heard go on to be text, out of sight, and where it
     * happened is noted ([HeldDictation]); see [heldFinal] for where they may go. Starting (nothing heard yet), or a problem
     * shown: cancelled, as before.
     */
    private fun interruptDictation() {
        if (!prefs.voiceKeepInterrupted) {
            dictation.cancel()
            return
        }
        val phase = dictation.ui.phase
        if (phase == DictationPhase.LISTENING || phase == DictationPhase.WORKING) {
            // "Show words as I speak": the words shown go first, so that the field is noted as the words will find it
            val shown = logic.previewing
            logic.endDictationPreview()
            val caret = if (shown) logic.expectedCaret() else null
            // one dictation is kept at a time: a newer one takes the place of words still waiting
            forgetHeld()
            heldAsking = false
            held = HeldDictation(
                currentInputConnection, logic.edits, caret?.get(0) ?: lastSelStart, caret?.get(1) ?: lastSelEnd, lastEditorInfo?.packageName, lastBindingUid,
                // private when it started or now (the input view may already be finishing: the field's profile, not the editor)
                sourcePrivate = dictationPrivate || fieldPrivateForDictation(),
            )
            mainHandler.postDelayed(heldTooLong, HELD_KEEP_MS)
        }
        dictation.interrupt()
    }

    /** The screen went off: the dictation is interrupted, and no offer stays drawn over the lock screen. */
    private fun dictationScreenOff() {
        interruptDictation()
        // the clipboard history is never shown over the lock screen: the panel closes, the button follows (see clipHistoryAllowedHere)
        if (clipOn()) {
            closeClipboardPanel()
            applyToolbar()
        }
        if (held != null && heldOfferShown != null) {
            heldOfferPutAway = true // back when a field starts or the keyboard is shown again, once the phone is unlocked
            renderDictation(dictation.ui)
        }
    }

    /**
     * The words may be written without asking: the keyboard is on screen on the very input connection the dictation was
     * interrupted on (that input has not finished since), the keyboard has made no edit there since, and the selection is where
     * it was. Screen off and on with the keyboard up, or the keyboard hidden and shown again in the same field, are such cases;
     * a field that only looks the same (another chat's empty box of the same app) is not.
     */
    private fun heldUntouched(h: HeldDictation): Boolean =
        inputViewStarted && !h.connectionGone && h.connection != null && currentInputConnection === h.connection &&
            logic.edits == h.edits && lastSelStart == h.selStart && lastSelEnd == h.selEnd && logic.dictationAllowed

    /**
     * [h] can no longer be written by itself ([heldUntouched] can never hold again: its input finished, or the keyboard edited
     * since): its connection is let go of, and words from a private field are dropped (they are never offered elsewhere), with
     * a notice. True if it was dropped.
     */
    private fun heldStale(h: HeldDictation): Boolean {
        if (!h.connectionGone && logic.edits == h.edits) return false
        h.connectionGone = true
        h.connection = null
        if (!h.sourcePrivate) return false
        // still being turned into text: dropped when it arrives (heldFinal)
        if (h.text == null) return false
        forgetHeld()
        noteHeldDropped(R.string.voice_held_private_dropped)
        renderDictation(dictation.ui)
        return true
    }

    /**
     * The words may be offered here ("Insert what you said" on the strip, a tap writes them): words from a field that was not
     * private, offered in a field of the same app and the same user (both user ids known, and equal) that dictation may write in
     * and that learns (never a password, incognito or no-suggestions field), the phone unlocked, and the offer not put away.
     */
    private fun heldOfferHere(h: HeldDictation): Boolean {
        if (h.text == null || h.sourcePrivate || !inputViewStarted || searching || beforeUnlock || heldOfferPutAway) return false
        if (h.pkg == null || lastEditorInfo?.packageName != h.pkg) return false
        val uid = lastBindingUid
        if (h.uid == null || uid == null || uid != h.uid) return false
        if (!logic.dictationAllowed || !InputLogic.learnsIn(profile, prefs.incognitoForce)) return false
        return !screenLocked()
    }

    private fun screenLocked(): Boolean {
        val k = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager ?: return false
        return orElse(true) { k.isKeyguardLocked || k.isDeviceLocked }
    }

    /** The words of an interrupted dictation are text now: written if [heldUntouched], otherwise kept to be offered. */
    private fun heldFinal(text: String, language: String?): Boolean {
        val h = held ?: return false
        h.text = text
        h.language = language
        when {
            heldUntouched(h) -> writeHeld(h)
            heldStale(h) -> {}
            else -> renderDictation(dictation.ui)
        }
        return true
    }

    /**
     * Writes [h]'s words into the current field (the same checks as any dictation: never a password field), learned only where
     * both the field they came from and this one learn.
     */
    private fun writeHeld(h: HeldDictation) {
        val text = h.text ?: return
        forgetHeld()
        val written = logic.dictationAllowed && logic.insertDictation(text, h.language, learn = !h.sourcePrivate)
        renderDictation(dictation.ui)
        refreshUndo()
        if (written) strip?.announceForAccessibility(getString(R.string.voice_held_inserted))
    }

    /** A field started: the waiting words go in if [heldUntouched], or are offered, or a dropped one is said to be. */
    private fun commitHeld() {
        heldOfferPutAway = false
        val noticed = heldNoticePending != 0 && inputViewStarted
        showHeldNotice()
        val h = held
        if (h == null) {
            if (noticed) renderDictation(dictation.ui)
            return
        }
        if (h.text == null && !dictation.finishingInBackground) {
            forgetHeld() // it ended without words
        } else if (h.text != null && heldUntouched(h)) {
            return writeHeld(h)
        } else if (inputViewStarted && currentInputConnection !== h.connection) {
            h.connectionGone = true // another connection is the current one: the old one is over
        }
        if (heldStale(h)) return
        renderDictation(dictation.ui)
    }

    /** The input [held] was interrupted on is over. */
    private fun heldInputEnded() {
        val h = held ?: return
        h.connectionGone = true
        heldStale(h)
    }

    /** The interrupted dictation started or stopped finishing out of sight. */
    private fun heldBackgroundChanged() {
        if (!dictation.finishingInBackground) {
            heldAsking = false
            if (held?.text == null) forgetHeld() // it ended without words (or was dropped)
        }
        renderDictation(dictation.ui)
    }

    /** Words were dropped: the strip says [message] now, or the next time the keyboard is on screen. */
    private fun noteHeldDropped(message: Int) {
        heldNoticePending = message
        showHeldNotice()
    }

    private fun showHeldNotice() {
        if (!inputViewStarted || heldNoticePending == 0) return // said when the keyboard is next on screen
        heldNoticeShown = heldNoticePending
        heldNoticePending = 0
        mainHandler.removeCallbacks(heldNoticeOver)
        mainHandler.postDelayed(heldNoticeOver, HELD_EXPIRED_SHOWN_MS)
    }

    /**
     * What the strip says while no dictation is shown, with "Keep what I said if dictation is interrupted": that waiting words
     * were dropped, that an interrupted dictation is still finishing (and, after a tap on the mic, whether to drop it or wait),
     * or the offer to insert its words here. Null otherwise, and always with the switch off (the strip of 0.1.32).
     */
    private fun heldStatus(): VoiceStripStatus? {
        val h = held
        val offer = if (h != null && heldNoticeShown == 0 && !dictation.finishingInBackground && heldOfferHere(h)) h.text else null
        if (offer == null) heldOfferShown = null
        return when {
            !inputViewStarted -> null
            heldNoticeShown != 0 -> VoiceStripStatus(getString(heldNoticeShown), transcript = false)
            dictation.finishingInBackground && h != null && heldAsking -> VoiceStripStatus(
                getString(R.string.voice_held_ask), transcript = false,
                actionLabel = getString(R.string.voice_held_drop_and_start), closeLabel = getString(R.string.voice_held_wait),
            )
            dictation.finishingInBackground && h != null -> VoiceStripStatus(getString(R.string.voice_held_finishing), transcript = false)
            offer != null -> {
                val preview = if (offer.length > HELD_PREVIEW_CHARS) offer.take(HELD_PREVIEW_CHARS).trimEnd() + "…" else offer
                if (heldOfferShown != offer) {
                    heldOfferShown = offer
                    heldOfferEdits = logic.edits
                    strip?.announceForAccessibility(getString(R.string.voice_held_ready, preview))
                }
                // shown as a transcript: the words are not read out by the strip again (the line above said them once)
                VoiceStripStatus(
                    getString(R.string.voice_held_preview, preview), transcript = true,
                    actionLabel = getString(R.string.voice_held_insert), closeLabel = getString(R.string.voice_held_dismiss),
                )
            }
            else -> null
        }
    }

    /** The pill of [heldStatus]: drop the dictation still finishing and start a new one, or insert the offered words here. */
    private fun onHeldAction() {
        val h = held ?: return
        if (dictation.finishingInBackground && heldAsking) {
            heldAsking = false
            forgetHeld()
            dictation.dropBackground()
            dictation.onMicTapped()
            return
        }
        if (h.text != null && heldOfferHere(h)) writeHeld(h)
    }

    /** The close button of [heldStatus]: keep waiting for the dictation still finishing, or drop the offered words. */
    private fun onHeldClose() {
        if (dictation.finishingInBackground && heldAsking) heldAsking = false else forgetHeld()
        renderDictation(dictation.ui)
    }

    /**
     * After every edit: words that can no longer be written by themselves let go of their connection (and from a private field
     * are dropped), and typing while the words are offered puts the offer away (until a field starts again).
     */
    private fun heldTyped() {
        val h = held ?: return
        if (heldStale(h)) return
        if (heldOfferShown == null || logic.edits == heldOfferEdits) return
        heldOfferPutAway = true
        renderDictation(dictation.ui)
    }

    private fun forgetHeld() {
        held = null
        heldOfferShown = null
        mainHandler.removeCallbacks(heldTooLong)
    }

    /** Voice typing on the Hinglish layout in Latin letters (its word table is read only at its first such dictation). */
    private val hinglishVoice by lazy { HinglishVoice.forKeyboard(this) }

    private class HandlerTimer(private val handler: Handler) : DictationTimer, SwipeTypingController.SwipeReleaseTimer {
        override fun postDelayed(delayMs: Long, task: Runnable) {
            handler.postDelayed(task, delayMs)
        }

        override fun cancel(task: Runnable) = handler.removeCallbacks(task)
    }

    // ---- KeyboardListener ----

    override fun onMic() {
        if (beforeUnlock) return // no voice typing before the first unlock (no mic is shown then either)
        if (searching) return // the keys write the emoji search while it is open, and a transcript must not land in the field
        if (dictation.finishingInBackground && held != null) {
            // an interrupted dictation is still finishing: a new one would throw its words away, so the strip asks first
            heldAsking = true
            renderDictation(dictation.ui)
            return
        }
        dictation.onMicTapped()
    }

    override fun onText(text: String, key: KeyDef, fromPopup: Boolean) {
        if (searching) return emoji.typeSearch(text)
        dictation.onUserTyped()
        closeToolbarForTyping()
        logic.onText(text)
        refreshUndo()
    }

    override fun onDelete(repeatCount: Int) {
        if (searching) return emoji.deleteSearch()
        dictation.onUserTyped()
        closeToolbarForTyping()
        logic.onDelete(repeatCount)
        refreshUndo()
    }

    override fun onSpace() {
        if (searching) return emoji.typeSearch(" ")
        dictation.onUserTyped()
        closeToolbarForTyping()
        logic.onSpace()
        refreshUndo()
    }

    override fun onEnter() {
        if (searching) return emoji.closeSearch()
        dictation.onUserTyped()
        logic.onEnter()
        refreshUndo()
    }

    override fun onLayerSwitch(target: LayerKind) {
        session.switchLayer(target)
        refreshLayout()
        applyToolbar()
        updateStrip()
    }

    override fun onLanguageSwitch() {
        val next = session.nextLanguage(prefs.enabledLayouts)
        if (next != null) setLanguage(next) else switchToNextKeyboard()
    }

    override fun onLanguagePicker() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
    }

    override fun onEmojiKey() {
        toolbarOpen = false
        strip?.toolbarOpen = false
        editing.closePanel()
        if (emoji.mode == EmojiController.Mode.CLOSED) emoji.openPanel() else emoji.closeAll()
    }

    override fun onPopupAction(action: String) {
        when (action) {
            PopupActions.SETTINGS -> openSettings()
            PopupActions.EMOJI -> onEmojiKey()
            PopupActions.CLIPBOARD -> openClipboardPanel()
            PopupActions.KEYBOARDS -> onLanguagePicker()
        }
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
        if (candidates.size != givenCount) InputViewEvents.state { "bar given ${candidates.size} words" }
        givenCount = candidates.size
        if (chipsDeclared) {
            chipGate()
            autofill.stepAside = chipsStepAside(candidates)
        }
        strip?.setCandidates(candidates)
        // Japanese and Chinese: the conversions of the reading, as one row that scrolls (docs/CJK.md)
        strip?.setConversion(if (io.github.namanwtf.kaon.ime.cjk.Cjk.converts(session.languageId)) candidates.map { it.text } else null)
        // learned addresses and numbers also show in email and phone fields, where the strip is otherwise empty
        val p = candidates.any { it.kind == CandidateKind.PERSONAL }
        if (p != personalShown) {
            personalShown = p
            updateStrip()
        }
    }

    /** How many suggestions the bar was given last (for the debug build's test notes only). */
    private var givenCount = -1

    override fun onWordFinished(typed: String, asTyped: Boolean, known: Boolean) = touch.onWordEnded(typed, asTyped, known)

    override fun onTextChangedElsewhere() = touch.onDelete()

    override fun onTextEnded() = touch.onTextEnded()

    override fun onAutoShift(shift: AutoShift) {
        keyboardView?.applyAutoShift(AddedLayouts.autoShift(session.languageId, shift))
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

    override fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String>) {
        // several languages at once: a word of another language than the layout's gets no emoji of the layout's language
        val w = if (word.isNotEmpty() && provider.isOtherLanguageWord(word, sentence, session.languageId, completed)) "" else word
        emoji.onWordContext(w, completed, startsSentence, sentence)
    }

    override fun onFlickWords(words: List<FlickWord>) {
        keyboardView?.setFlickWords(words)
    }

    // ---- gestures: the interpreter has decided, this does it ----

    private inner class ServiceGestureHost : GestureHost {
        override fun onFlickWord(word: String) {
            if (searching) return
            dictation.onUserTyped()
            logic.onFlickWord(word)
            refreshUndo()
        }

        override fun onFlickSymbol(text: String) {
            if (searching) return emoji.typeSearch(text)
            dictation.onUserTyped()
            logic.onText(text)
            refreshUndo()
        }

        override fun onFlickLayer(target: LayerKind) = onLayerSwitch(target)

        override fun onDeleteWord(words: Int): Boolean {
            if (searching) {
                emoji.deleteSearchWord()
                return true
            }
            dictation.onUserTyped()
            touch.onDelete()
            val deleted = logic.deleteWord(words)
            refreshUndo()
            return deleted
        }

        override fun onUndoWordDeletion() {
            if (searching) return
            logic.undoWordDeletion()
            refreshUndo()
        }

        override fun canUndoWordDeletion(): Boolean = !searching && logic.canUndoWordDeletion()

        // slide left from backspace (the logic does the work; the emoji search box has no words to select)
        override fun onDeleteSlideArm(): Boolean = !searching && logic.armDeleteSlide()
        override fun onDeleteSlideDisarm() = logic.disarmDeleteSlide()
        override fun onDeleteSlideStart(): Boolean = !searching && logic.beginDeleteSlide().also { if (it) { dictation.onUserTyped(); touch.onDelete() } }
        override fun onDeleteSlideSelect(units: Int): Int = logic.selectForDeleteSlide(units)
        override fun onDeleteSlideEnd(delete: Boolean): Boolean = logic.endDeleteSlide(delete).also { refreshUndo() }

        override fun onTrackpadStart() {
            touch.onDelete() // the cursor goes elsewhere, perhaps to fix a word: what was just typed is not learned
            editing.trackpadStart()
            if (!searching) logic.beginCursorBurst()
        }

        override fun onTrackpadMove(columns: Int, rows: Int) {
            if (!searching && !editing.trackpadMove(columns, rows)) logic.moveCursor(columns, rows)
        }

        override fun onTrackpadSelect() {
            if (!searching) editing.trackpadSelect()
        }

        override fun trackpadSelectAllowed(): Boolean = !searching

        override fun onTrackpadEnd() {
            editing.trackpadEnd()
            if (!searching) logic.endCursorBurst()
            refreshUndo()
        }
    }

    // ---- emoji panel, toolbar and the Undo chip ----

    /** The emoji search is open: the letter keys write its query, not the field. */
    private val searching: Boolean get() = emoji.mode == EmojiController.Mode.SEARCH

    private var toolbarOpen = false

    /** The open toolbar hides the suggestions: the first letter typed closes it, so a bold autocorrection is never hidden. */
    private fun closeToolbarForTyping() {
        if (!toolbarOpen) return
        toolbarOpen = false
        strip?.toolbarOpen = false
    }
    private var toolbarApplied = false
    private var shownSections: List<EmojiSection>? = null
    private var carriedPanelScroll: Float? = null

    private val undoState = UndoChipState()
    private var currentUndo: UndoOffer? = null
    private var undoShown = false
    private val undoTick = Runnable { refreshUndo() }
    private val releaseEmoji = Runnable { if (!inputViewStarted) emoji.release() }

    /** Abandons the keys held when the input finished (see [onFinishInputView]). */
    private val cancelHeldKeys = Runnable {
        heldKeysPending = false
        keyboardView?.cancelTouches()
    }

    /** [cancelHeldKeys] is posted and has not run yet. */
    private var heldKeysPending = false

    /** The selection the field reported last (the field's start, then each [onUpdateSelection]). */
    private var lastSelStart = -1
    private var lastSelEnd = -1

    /** What told the field that ended with keys held apart from its kind, id and app (see [sameFieldAsEnded]). */
    private class EndedField(val imeOptions: Int, val hint: String?, val label: String?, val selStart: Int, val selEnd: Int)

    private var endedField: EndedField? = null

    /**
     * Whether [info] is the field that just ended (its kind, id and app are compared by the caller): the same options, hint
     * and label, and its selection where the old connection last reported it. Unsure is no.
     */
    private fun sameFieldAsEnded(info: EditorInfo): Boolean {
        val e = endedField ?: return false
        return e.selStart >= 0 && info.initialSelStart == e.selStart && info.initialSelEnd == e.selEnd &&
            info.imeOptions == e.imeOptions && info.hintText?.toString() == e.hint && info.label?.toString() == e.label
    }

    private fun applyToolbar() {
        val sv = strip ?: return
        // the Translate button: only where translation is allowed; an open bar closes where it is not (a password shown)
        val translate = translationAllowed()
        if (!translate && translateBar.open) translateBar.close()
        editing.translateOffered = translate
        editing.translateOpen = translateBar.open
        // the Writing help button: likewise, only where writing help is allowed
        val writing = writingAllowed()
        if (!writing && writingPanel.open) writingPanel.close()
        editing.writingOffered = writing
        editing.writingOpen = writingPanel.open
        editing.writingFirst = writing && prefs.writingSelectionFirst
        // the Clipboard button: only where the history may be shown; an open panel closes where it may not (a password shown)
        val clips = clipHistoryAllowedHere()
        if (!clips) closeClipboardPanel()
        editing.clipboardOffered = clips
        editing.clipboardOpen = clipPanelOpen
        // plain text fields only: a web address, an email address or a password is no place for emoji, and those fields keep the strip hidden as before
        // (and the letters page: the symbols pages keep their strip as it was)
        val want = prefs.toolbarButton && profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT && !profile.isPassword &&
            session.layer == LayerKind.LETTERS
        if (want == toolbarApplied) {
            // the same toolbar: its buttons may still have changed (the settings) or show another state
            if (want) sv.toolbarItems = editing.toolbarItems()
            return
        }
        toolbarApplied = want
        // the buttons: those of 0.1.13 (Emoji, Settings) or the user's choice (see EditingTools)
        sv.toolbarItems = if (want) editing.toolbarItems() else emptyList()
        if (!want) {
            toolbarOpen = false
            sv.toolbarOpen = false
            editing.closePanel() // opened from the toolbar only
            closeClipboardPanel()
        }
    }

    /**
     * Whether this field offers translation (docs/TRANSLATE.md): the *Translate button* switch is on, a language is on the
     * phone (asked only then, and answered from memory after the first time), the phone can run the engine, it has been
     * unlocked since it started, and the field may learn: never in a password, incognito (the app's flag or Kaon's switch) or
     * no-suggestions field. The toolbar itself shows only in plain text fields.
     */
    private fun translationAllowed(): Boolean = TranslateBar.allowedIn(
        profile, prefs.incognitoForce, beforeUnlock, prefs.translateButton,
        supported = { io.github.namanwtf.kaon.translation.TranslationModels.supported(this) },
        installed = { io.github.namanwtf.kaon.translation.TranslationModels.installedLanguages(this) },
    )

    /** The translation bar's view, put above the strip the first time it is needed in this input view. */
    private fun translateBarView(): TranslateBarView? {
        translateView?.let { return it }
        val column = translateColumn ?: return null
        val v = TranslateBarView(this)
        v.visibility = View.GONE
        theme?.let(v::setTheme)
        column.addView(v, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        translateView = v
        translateBar.attach(v)
        return v
    }

    /**
     * Whether this field offers writing help (docs/WRITING_HELP.md): the *Writing help button* switch is on, writing help is on
     * the phone (asked only then, answered from memory after the first time), it has been unlocked since it started, and the
     * field may learn: never in a password, incognito or no-suggestions field. The toolbar itself shows only in plain text fields.
     */
    private fun writingAllowed(): Boolean = WritingPanel.allowedIn(
        profile, prefs.incognitoForce, beforeUnlock, prefs.writingHelpButton,
        installed = { io.github.namanwtf.kaon.writing.WritingFiles.installed(this) },
        beforeDownload = prefs.writingButtonBeforeDownload,
        supported = { io.github.namanwtf.kaon.writing.WritingFiles.supported(this) },
    )

    /** The writing panel's view, put above the strip the first time it is needed in this input view. */
    private fun writingPanelView(): io.github.namanwtf.kaon.keyboard.WritingPanelView? {
        writingView?.let { return it }
        val column = translateColumn ?: return null
        val v = io.github.namanwtf.kaon.keyboard.WritingPanelView(this)
        v.visibility = View.GONE
        theme?.let(v::setTheme)
        column.addView(v, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        writingView = v
        writingPanel.attach(v)
        return v
    }

    private inner class WritingHost : WritingPanel.Host {
        override fun panelChanged() {
            editing.writingOpen = writingPanel.open
            refreshToolbar()
        }
        override fun textReplaced() {
            refreshUndo()
            refreshToolbar()
        }
        override fun showChanges(): Boolean = prefs.writingShowChanges
        override fun tryAgain(): Boolean = prefs.writingTryAgain
        override fun checkSuggestions(): Boolean = prefs.writingCheckSuggestions
        override fun downloadOffer(): String? {
            val c = this@KaonInputMethodService
            if (io.github.namanwtf.kaon.writing.WritingFiles.installed(c)) return null
            val bytes = io.github.namanwtf.kaon.writing.WritingFiles.downloadBytes(c)
            val tenths = (bytes * 10 + 1_048_575) / 1_048_576
            return getString(R.string.writing_panel_offer, "${tenths / 10}.${tenths % 10} MB")
        }
        override fun openDownload() = openWritingDownload()
        override fun styles(): Set<io.github.namanwtf.kaon.writing.WritingStyle> = io.github.namanwtf.kaon.writing.WritingFiles.styles(this@KaonInputMethodService)
    }

    private inner class TranslateHost : TranslateBar.Host {
        override fun keyboardLanguage(): String? = io.github.namanwtf.kaon.translate.LanguagePairs.languageOf(KdicDictionaries.languageOf(session.languageId))
        override fun barChanged() {
            editing.translateOpen = translateBar.open
            refreshToolbar()
        }
        override fun textReplaced() {
            refreshUndo()
            refreshToolbar()
        }
        private val lowMemory by lazy { io.github.namanwtf.kaon.translation.TranslationModels.lowMemory(this@KaonInputMethodService) }
        override fun lowMemory(): Boolean = lowMemory
    }

    private fun onToolbarItem(id: Int) {
        if (editing.onToolbarItem(id)) return // undo, redo and the switches leave the toolbar open
        toolbarOpen = false
        strip?.toolbarOpen = false
    }

    /** What the toolbar's buttons show (undo possible, a switch flipped); nothing to do unless one of them can change. */
    private fun refreshToolbar() {
        if (toolbarApplied && editing.toolbarIsLive()) strip?.toolbarItems = editing.toolbarItems()
    }

    /** The editing keys in place of the letters while they are open (the emoji panel and they never show together). */
    private fun renderEditing() {
        val ep = editPanel ?: return
        val kv = keyboardView ?: return
        val on = editing.panelOpen
        ep.selecting = editing.selectMode
        ep.hasSelection = editing.hasSelection
        ep.canUndo = logic.canUndo()
        ep.canRedo = logic.canRedo()
        if (on && emoji.mode != EmojiController.Mode.CLOSED) emoji.closeAll()
        if (on) closeClipboardPanel()
        if (on == (ep.visibility == View.VISIBLE)) return
        if (on) kv.cancelTouches()
        ep.visibility = if (on) View.VISIBLE else View.GONE
        kv.visibility = if (on || emoji.mode == EmojiController.Mode.PANEL || clipPanelOpen) View.GONE else View.VISIBLE
        if (on) ep.relayout()
    }

    private inner class EditingHost : EditingTools.Host {
        override fun toggleEmoji() = if (emoji.mode == EmojiController.Mode.CLOSED) emoji.openPanel() else emoji.closeAll()
        override fun openSettings() = this@KaonInputMethodService.openSettings()
        override fun editingChanged() = renderEditing()
        override fun toolbarChanged() {
            refreshToolbar()
            renderEditing()
        }
        override fun toggleClipboard() = if (clipPanelOpen) closeClipboardPanel() else openClipboardPanel()
        override fun toggleTranslate() {
            if (!translationAllowed()) return
            // one bar above the strip at a time: the writing panel closes (it is never open for those without writing help)
            if (!translateBar.open && writingPanel.open) writingPanel.close()
            if (!translateBar.open) translateBarView()
            translateBar.toggle(io.github.namanwtf.kaon.translation.TranslationModels.installedLanguages(this@KaonInputMethodService))
        }
        override fun toggleWriting() {
            if (!writingAllowed()) return
            if (!writingPanel.open && translateBar.open) translateBar.close()
            if (!writingPanel.open) writingPanelView()
            writingPanel.toggle()
        }
    }

    /** The writing panel's Download: Settings, Writing help, with its download's confirmation (the download is the settings'). */
    private fun openWritingDownload() {
        if (beforeUnlock) return
        val component = packageManager.getLaunchIntentForPackage(packageName)?.component ?: return
        val intent = Intent().setComponent(component)
            .putExtra(WritingPanel.EXTRA_DOWNLOAD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    /**
     * Opens Kaon's settings from the keyboard. The launcher intent of this very package is reused with its action and category
     * taken off: the component is all that is left, and the settings then do not read this as "started from the launcher" (which
     * is what lets them run the update check the user switched on). The settings are never named here (see docs/UPDATES.md).
     */
    private fun openSettings() {
        if (beforeUnlock) return // the settings cannot open before the first unlock (they are not direct boot aware)
        val component = packageManager.getLaunchIntentForPackage(packageName)?.component ?: return
        val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    /** Shows what [emoji] says: the panel in place of the keys, or the search in the strip, or just the letters. */
    private fun renderEmoji() {
        val pv = panel ?: return
        val kv = keyboardView ?: return
        val mode = emoji.mode
        val panelOn = mode == EmojiController.Mode.PANEL
        if (panelOn != (pv.visibility == View.VISIBLE)) InputViewEvents.state { "emoji panel ${if (panelOn) "open" else "closed"}" }
        pv.rtl = session.language().rtl
        // the data was freed while the keyboard was hidden (or the language changed): read it again
        if (panelOn) emoji.preload()
        if (mode != EmojiController.Mode.CLOSED) loadStickers() else closeStickers()
        pv.notice = when {
            !panelOn -> null
            emoji.unsent != null -> getString(R.string.sticker_not_accepted)
            emoji.sendFailed -> getString(R.string.sticker_failed)
            else -> null
        }
        pv.noticeAction = if (panelOn && emoji.unsent != null) getString(R.string.ui_cl_share) else null
        if (panelOn) {
            val sections = emoji.sections()
            if (sections !== shownSections) {
                val firstFill = shownSections == null
                pv.setSections(sections, keepScroll = !firstFill)
                shownSections = sections
                if (firstFill && sections.isNotEmpty()) carriedPanelScroll?.let { pv.scrollOffset = it }
                if (sections.isNotEmpty()) carriedPanelScroll = null
            }
        } else {
            shownSections = null
            carriedPanelScroll = null
        }
        pv.placeholder = when {
            !panelOn || emoji.sections().isNotEmpty() -> null
            emoji.loadFailed -> getString(R.string.emoji_load_failed)
            else -> getString(R.string.emoji_loading)
        }
        if (panelOn) kv.cancelTouches()
        if (panelOn) editing.closePanel()
        if (panelOn) closeClipboardPanel()
        pv.visibility = if (panelOn) View.VISIBLE else View.GONE
        kv.visibility = if (panelOn || editing.panelOpen || clipPanelOpen) View.GONE else View.VISIBLE
        strip?.setSearch(if (mode == EmojiController.Mode.SEARCH) emoji.searchState() else null)
        updateStrip()
        updateSwipe()
    }

    /**
     * Reads which stickers are on the phone, once per opening of the panel, on the stickers' worker (two folders, one small index):
     * the Stickers tab appears when there are some. Not before the unlock, not with Stickers off, not in a password or incognito field.
     */
    private fun loadStickers() {
        if (stickersAsked || !stickersHere()) return
        stickersAsked = true
        val files = AppStorage.filesDir(this)
        stickerWorker.execute {
            val c = io.github.namanwtf.kaon.keyboard.stickers.StickerCatalog.read(files)
            mainHandler.post { if (emoji.mode != EmojiController.Mode.CLOSED && !c.sameAs(emoji.stickers)) emoji.stickers = c }
        }
    }

    /** The panel closed: the stickers' pictures go (the list of them stays, small, until the emoji data is freed). */
    private fun closeStickers() {
        stickersAsked = false
        stickerThumbs.clear()
    }

    private fun stickersHere(): Boolean = prefs.stickers && !beforeUnlock && !profile.isPassword && !logic.incognito

    /** Looks at what can be undone and shows, moves or removes the chip; one timer for the next change, and none while nothing is offered. */
    private fun refreshUndo() {
        if (clipOffer != null && logic.edits != clipEdits) hideClip() // something was typed: the offer is over
        heldTyped() // and the words of an interrupted dictation are put away for now
        if (packNoticeFor != null && logic.edits != packNoticeEdits) hidePackNotice() // and the language pack notice
        refreshToolbar()
        if (editing.panelOpen) renderEditing()
        val sv = strip ?: return
        val now = SystemClock.uptimeMillis()
        val offer = if (inputViewStarted) logic.undoOffer() else null
        currentUndo = offer
        undoState.update(offer?.token, now)
        val visible = offer != null && undoState.visible(now)
        mainHandler.removeCallbacks(undoTick)
        val next = undoState.nextChangeAt(now)
        if (next >= 0) mainHandler.postDelayed(undoTick, (next - now).coerceAtLeast(1L))
        if (visible != undoShown) {
            undoShown = visible
            if (visible && offer != null) {
                val d = if (offer.kind == UndoKind.WORD_DELETION) R.string.undo_chip_word else R.string.undo_chip_correction
                sv.showUndo(getString(R.string.undo_chip), getString(d))
            } else sv.showUndo(null)
            updateStrip()
        }
    }

    // ---- the copied-text chip (see ClipboardChip) ----

    /** What was copied a moment ago, while the strip offers it; null otherwise. Never stored anywhere else. */
    private var clipOffer: ClipOffer? = null

    /** [InputLogic.edits] when the offer was made: any edit since then ends it. */
    private var clipEdits = 0L
    private val clipExpire = Runnable { hideClip() }

    /**
     * The time stamp (only that, a number: no text) of the last clip the user pasted from the chip or dismissed: that clip is
     * never offered again. And of the clip last offered, with the fields it was offered in (kind, id and app, at most
     * [CLIP_FIELDS_KEPT]): back in one of them (the keyboard hidden and shown, after typing took the chip away) it is not
     * offered a second time there. A new clip starts the list again.
     */
    private var clipDoneStamp = 0L
    private var clipOfferedStamp = 0L
    private val clipOfferedFields = ArrayList<Triple<Int, Int, String?>>(CLIP_FIELDS_KEPT)

    /**
     * The chip may be offered in this field: the setting is on, the letters of a text field (plain, email or web address) that is
     * not a password field, does not ask for no suggestions and is not incognito (forced incognito included).
     */
    private fun clipAllowedHere(): Boolean =
        prefs.clipboardSuggest && profile.layer == LayerKind.LETTERS && !profile.isPassword && !profile.noSuggestions && logic.learningAllowed

    /** What a field start's look at the clipboard ([lookAtClipboard]) read for the chip: offered now. */
    private fun offerClip(look: ClipLook, now: Long) {
        val offer = ClipboardChip.offerFor(look, now) ?: return
        val field = lastField
        clipOffer = offer
        if (offer.timestamp != clipOfferedStamp) {
            clipOfferedStamp = offer.timestamp
            clipOfferedFields.clear()
        }
        if (field != null) {
            if (clipOfferedFields.size >= CLIP_FIELDS_KEPT) clipOfferedFields.removeAt(0)
            clipOfferedFields += field
        }
        clipEdits = logic.edits
        mainHandler.postDelayed(clipExpire, (ClipboardChip.WINDOW_MS - offer.ageMs).coerceAtLeast(1L))
    }

    /** The user pasted the offered clip or dismissed it: it is not offered again. */
    private fun clipDone() {
        clipOffer?.let { clipDoneStamp = it.timestamp }
    }

    private fun showClip() {
        val sv = strip ?: return
        val offer = clipOffer
        when {
            offer == null -> sv.setClip(null)
            offer.hidden -> sv.setClip(getString(R.string.clip_chip_paste), getString(R.string.clip_chip_description_hidden))
            else -> sv.setClip(offer.preview, getString(R.string.clip_chip_description, offer.preview))
        }
        updateStrip()
    }

    private fun hideClip() {
        mainHandler.removeCallbacks(clipExpire)
        if (clipOffer == null && strip?.clipLabel == null) return
        clipOffer = null
        showClip()
    }

    private fun onClipChip() {
        val offer = clipOffer ?: return
        if (searching) return
        dictation.onUserTyped()
        clipDone()
        hideClip()
        logic.pasteText(offer.text)
        refreshUndo()
    }

    // ---- the clipboard history (ClipboardHistory.kt; "Keep a clipboard history", off by default; docs/PRIVACY.md) ----

    /** The history's panel, in place of the keys while open; made only while the setting is on. */
    private var clipPanel: ClipboardPanelView? = null
    private var clipPanelOpen = false

    /** The history's store, made the first time it is needed with the setting on, never before the first unlock. */
    private var clipHistory: ClipboardHistoryStore? = null

    /** What was seen of the clipboard (time stamps only, in memory): see [ClipCapture]. */
    private val clipCapture = ClipCapture()

    private fun clipKeepMs(): Long = ClipHistoryRules.keepMs(prefs.clipboardHistoryKeep)

    /**
     * The switch is on and was turned on in this install (its mark, [ClipboardHistoryStore.MARK], is there): settings carried
     * from another phone, where the switch was on, do not turn the history on here. Found out on the history's thread when the
     * keyboard starts with the switch on and whenever it is turned on ([checkClipMark]); until then, off.
     */
    @Volatile
    private var clipMarked = false

    /** The clipboard history is on: after the first unlock, the switch on, and its mark found. */
    private fun clipOn(): Boolean = !beforeUnlock && prefs.clipboardHistory && clipMarked

    /** Looks for the history's mark (after a mark being made, on the same thread); the switch goes back off without it. */
    private fun checkClipMark() {
        ClipboardHistoryStore.confirmOn(this, prefs) { ok ->
            mainHandler.post {
                val on = ok && prefs.clipboardHistory // switched off meanwhile: it stays off
                if (destroyed || on == clipMarked) return@post
                clipMarked = on
                if (!on) forgetClipHistory()
                applySettings(animateTheme = false) // the Clipboard button and the comma entry follow
            }
        }
    }

    private fun clipHistoryStore(): ClipboardHistoryStore? {
        if (!clipOn()) return null
        clipHistory?.let { return it }
        val store = ClipboardHistoryStore.forApp(this, enabled = { clipMarked && orElse(false) { prefs.clipboardHistory } }, deliver = { r -> mainHandler.post(r) })
        store.listener = { renderClipboard() }
        clipHistory = store
        return store
    }

    /** A field where clips may be taken and offered: not a password field, and one that may learn (not incognito, by the app's flag or Kaon's switch, nor asking for no suggestions). */
    private fun clipFieldAllowed(): Boolean = !profile.isPassword && logic.learningAllowed

    /** The user or profile (a work profile is one) of the app whose field the keyboard is in; null: unknown. */
    private fun clipUser(): Int? = lastBindingUid?.let { it / ClipHistoryRules.PER_USER_RANGE }

    /**
     * Whether the history may be shown and filled in this field: the setting on, after the first unlock, [clipFieldAllowed],
     * the field's user known, and the phone not locked (never over the lock screen, as the personal chips).
     */
    private fun clipHistoryAllowedHere(): Boolean =
        clipOn() && clipFieldAllowed() && clipUser() != null && !screenLocked()

    /**
     * The one look at the clipboard ([ClipboardChip.look]), when a field starts or the history's panel opens: the copied-text
     * chip's offer where [offerChip] and [clipAllowedHere], and the clipboard history where it is on (see [ClipCapture] for
     * what it keeps). While the phone is locked the history does not look; in a private field it reads no text, only the clip's
     * time stamp, and drops this visit's clips.
     */
    private fun lookAtClipboard(offerChip: Boolean) {
        val chip = offerChip && clipAllowedHere()
        val on = clipOn()
        val privateHere = on && !clipFieldAllowed()
        val user = clipUser()
        val history = on && user != null && !screenLocked()
        if (!chip && !history) {
            if (privateHere) clipCapture.privateField(0L)
            return
        }
        val now = System.currentTimeMillis()
        val field = lastField
        val keepMs = clipKeepMs()
        var chipWants = false
        var historyWants = false
        val look = ClipboardChip.look(this) { f ->
            chipWants = chip && ClipboardChip.wants(f, now) { s -> s == clipDoneStamp || (s == clipOfferedStamp && field in clipOfferedFields) }
            historyWants = history && !privateHere && user != null && clipCapture.consider(f, keepMs, user)
            chipWants || historyWants
        }
        if (history) {
            val store = clipHistoryStore()
            if (privateHere) {
                val stamp = look?.facts?.stamp ?: 0L
                clipCapture.privateField(stamp)
                if (stamp != 0L) store?.forgetStamp(stamp) // a clip kept before goes: it is probably about to be pasted here
            } else if (historyWants) {
                clipCapture.take(look?.text)
            }
        }
        if (chipWants && look != null) offerClip(look, now)
    }

    /**
     * The keyboard is hidden: the visit is over. Its clips are sealed into the history, the newest only if it is still on the
     * clipboard (one time stamp is read, no text): a password manager clearing the clipboard is a sign that it was a password.
     */
    private fun endClipVisit() {
        if (clipCapture.visit.isEmpty()) return
        val keep = clipCapture.endVisit(ClipboardChip.stampNow(this))
        if (keep.isNotEmpty()) clipHistoryStore()?.keep(keep, clipKeepMs())
    }

    /**
     * Any field starts ([onStartInput]: also one the keyboard is not shown in, a hardware keyboard's or a password manager's own,
     * so with no look at the clipboard). Not private: the last visit's newest clip, waiting in memory, is kept now. Private (a
     * password, incognito or no-suggestions field): it is dropped, and so is a clip kept that way if it may still be on the
     * clipboard (see [ClipCapture.privateStart]). With the keyboard hidden, the history leaves memory again at once.
     */
    private fun clipFieldStarts(info: EditorInfo?) {
        val p = orElse(null) { InputProfile.from(info) }
        val private = p == null || p.isPassword || !InputLogic.learnsIn(p, prefs.incognitoForce)
        val keepMs = clipKeepMs()
        if (private) {
            val stamp = clipCapture.privateStart()
            if (stamp == 0L) return
            val store = clipHistoryStore() ?: return
            store.forgetStamp(stamp)
            if (!isInputViewShown) store.release(keepMs)
        } else {
            val clip = clipCapture.openStart() ?: return
            val store = clipHistoryStore() ?: return
            store.keep(listOf(clip), keepMs)
            if (!isInputViewShown) store.release(keepMs)
        }
    }

    /** The setting went off: the history goes (its file too, whether or not this keyboard opened it), and so do the clips in memory. */
    private fun forgetClipHistory() {
        clipMarked = false
        closeClipboardPanel()
        clipCapture.clear()
        val store = clipHistory
        if (store != null) {
            store.listener = null
            store.deleteAll()
        } else {
            ClipboardHistoryStore.deleteHistory(this)
        }
        clipHistory = null
    }

    private fun newClipPanel(kv: KeyboardView): ClipboardPanelView {
        val cp = ClipboardPanelView(this)
        cp.sizeSource = kv
        cp.feedback = { kv.feedback.keyDown(cp, KeyType.TEXT) }
        cp.listener = ClipPanelListener()
        cp.visibility = View.GONE
        return cp
    }

    private fun openClipboardPanel() {
        if (!clipHistoryAllowedHere()) return
        val store = clipHistoryStore() ?: return
        if (clipPanel == null) {
            // switched on while these views were up: the panel joins them now, after the editing keys
            val kv = keyboardView ?: return
            val root = container ?: return
            val cp = newClipPanel(kv)
            theme?.let(cp::setTheme)
            root.addView(cp, root.indexOfChild(editPanel) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            clipPanel = cp
        }
        if (emoji.mode != EmojiController.Mode.CLOSED) emoji.closeAll()
        editing.closePanel()
        clipPanelOpen = true
        lookAtClipboard(offerChip = false) // what was copied since the field started
        store.refresh(clipKeepMs()) // expired clips go now, not on a timer
        renderClipboard()
    }

    /** The panel closes, and lets go of the clips it showed. */
    private fun closeClipboardPanel() {
        clipPanel?.clear()
        if (!clipPanelOpen) return
        clipPanelOpen = false
        renderClipboard()
    }

    /** Shows the history's panel in place of the keys while it is open: the kept clips as the store last said, and this visit's. */
    private fun renderClipboard() {
        if (clipPanelOpen && screenLocked()) clipPanelOpen = false // locked with the panel open (no screen-off): it closes
        editing.clipboardOpen = clipPanelOpen
        refreshToolbar()
        val cp = clipPanel ?: return
        val kv = keyboardView ?: return
        val on = clipPanelOpen
        if (!on) cp.clear()
        if (on) {
            val store = clipHistory
            val clips = clipUser()?.let { ClipHistoryRules.forPanel(store?.clips.orEmpty(), clipCapture.visit, it) }.orEmpty()
            cp.show(clips, settled = store?.ready == true)
        }
        if (on == (cp.visibility == View.VISIBLE)) return
        if (on) kv.cancelTouches()
        cp.visibility = if (on) View.VISIBLE else View.GONE
        kv.visibility = if (on || editing.panelOpen || emoji.mode == EmojiController.Mode.PANEL) View.GONE else View.VISIBLE
    }

    private inner class ClipPanelListener : ClipboardPanelView.Listener {
        override fun onPaste(clip: HistoryClip) {
            closeClipboardPanel()
            if (!clipHistoryAllowedHere() || clip.user != clipUser() || searching) return
            dictation.onUserTyped()
            logic.pasteText(clip.text) // pasted text is never shown to the provider: never learned
            refreshUndo()
        }

        override fun onPin(clip: HistoryClip, pinned: Boolean) {
            if (lockedNow()) return
            clipHistory?.setPinned(clip, pinned, clipKeepMs()) {
                android.widget.Toast.makeText(this@KaonInputMethodService, R.string.clip_history_pinned_full, android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        override fun onDelete(clip: HistoryClip) {
            if (lockedNow()) return
            clipCapture.drop(clip)
            clipHistory?.remove(clip)
            renderClipboard()
        }

        override fun onClearAll() {
            if (lockedNow()) return
            clipCapture.drop(null)
            clipHistory?.clearUnpinned()
            renderClipboard()
            clipPanel?.announceForAccessibility(getString(R.string.clip_history_cleared))
        }

        override fun onClose() = closeClipboardPanel()

        /** Locked with the panel open (no screen-off to close it): nothing is done, and the panel closes. */
        private fun lockedNow(): Boolean {
            if (!screenLocked()) return false
            closeClipboardPanel()
            return true
        }
    }

    private fun onUndoChip() {
        val offer = currentUndo ?: return
        dictation.onUserTyped()
        logic.performUndo(offer)
        refreshUndo()
    }

    private inner class PanelListener : EmojiPanelView.Listener {
        override fun onEmoji(item: EmojiItem, section: EmojiSection) {
            emoji.choose(item)
            refreshUndo()
        }

        override fun onRemoveRecent(item: EmojiItem) = emoji.removeRecent(item)

        override fun onTone(item: EmojiItem, tone: Int) {
            emoji.chooseTone(item, tone)
            refreshUndo()
        }

        override fun onBackspace(repeatCount: Int) {
            dictation.onUserTyped()
            logic.onDelete(repeatCount)
            refreshUndo()
        }

        override fun onClose() = emoji.closeAll()

        override fun onSearch() = emoji.openSearch(stickers = panel?.onStickerTab() == true)

        override fun onNotice(act: Boolean) {
            val s = emoji.unsent
            emoji.clearNotice()
            if (act && s != null) {
                io.github.namanwtf.kaon.ime.StickerSender.share(this@KaonInputMethodService, s, getString(R.string.ui_cl_share))
            }
        }
    }

    private fun showEmojiSuggestions(items: List<EmojiItem>) {
        strip?.setEmojiSuggestions(
            items.map { it.display },
            items.map { getString(R.string.emoji_suggestion_description, it.entry?.name?.ifEmpty { null } ?: it.display) },
        )
    }

    private inner class EmojiHost : EmojiController.Host {
        override fun insertEmoji(text: String): Boolean {
            dictation.onUserTyped()
            return logic.insertEmoji(text)
        }

        override fun insertSuggestedEmoji(text: String): Boolean = insertSuggestedEmoji(text, null)

        override fun insertSuggestedEmoji(text: String, completeTo: String?): Boolean {
            dictation.onUserTyped()
            return logic.insertEmoji(text, suggestion = true, completeTo = completeTo)
        }

        override fun suggestionsChanged(items: List<EmojiItem>) = showEmojiSuggestions(items)

        override fun mayRemember(): Boolean = logic.learningAllowed
        override fun layoutId(): String = session.languageId

        override fun categoryTitle(category: EmojiCategory): String = getString(
            when (category) {
                EmojiCategory.SMILEYS -> R.string.emoji_cat_smileys
                EmojiCategory.PEOPLE -> R.string.emoji_cat_people
                EmojiCategory.ANIMALS -> R.string.emoji_cat_animals
                EmojiCategory.FOOD -> R.string.emoji_cat_food
                EmojiCategory.ACTIVITIES -> R.string.emoji_cat_activities
                EmojiCategory.TRAVEL -> R.string.emoji_cat_travel
                EmojiCategory.OBJECTS -> R.string.emoji_cat_objects
                EmojiCategory.SYMBOLS -> R.string.emoji_cat_symbols
                EmojiCategory.FLAGS -> R.string.emoji_cat_flags
            },
        )

        override fun kaomojiTitle(id: String): String = Comfort.kaomojiTitle(this@KaonInputMethodService, id)
        override val kaomojiTabTitle: String get() = getString(R.string.emoji_kaomoji)
        override val recentsTitle: String get() = getString(R.string.emoji_cat_recents)
        override val searchHint: String get() = getString(R.string.emoji_search_hint)
        override val searchEmpty: String get() = getString(R.string.emoji_empty_search)
        override fun changed() = renderEmoji()

        override fun stickersAllowed(): Boolean = stickersHere()

        override fun insertSticker(sticker: io.github.namanwtf.kaon.keyboard.stickers.Sticker): EmojiController.StickerSend {
            dictation.onUserTyped()
            return StickerSender.send(this@KaonInputMethodService, currentInputConnection, currentInputEditorInfo, sticker) {
                logic.finishForContent()
            }
        }

        override val stickersTitle: String get() = getString(R.string.stickers)
        override val recentStickersTitle: String get() = getString(R.string.sticker_recent)
        override val ownStickersTitle: String get() = getString(R.string.ui_stickers_own)
        override val stickerSearchHint: String get() = getString(R.string.sticker_search_hint)
    }

    companion object {
        /**
         * The field was handed to another keyboard before the first unlock ([stepAside]): once per process, so a keyboard
         * brought back by the user is not handed over again; a process Android ends and starts again (an idle keyboard may be
         * ended) asks once more.
         */
        @Volatile
        internal var steppedAside = false

        /**
         * The keyboard to hand a field to before the first unlock, of [enabled] (not of [ownPackage]): one that can type, that is
         * one with a keyboard subtype that is not auxiliary, or with no subtypes at all (a keyboard that declares none is
         * one); a voice-only or handwriting-only input method is never picked. One that came with the phone first. Null: none.
         */
        internal fun handOverTo(enabled: List<android.view.inputmethod.InputMethodInfo>, ownPackage: String): android.view.inputmethod.InputMethodInfo? =
            enabled.filter { it.packageName != ownPackage && canType(it) }
                .sortedByDescending { (it.serviceInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 }
                .firstOrNull()

        private fun canType(info: android.view.inputmethod.InputMethodInfo): Boolean =
            info.subtypeCount == 0 || (0 until info.subtypeCount).map(info::getSubtypeAt).any { it.mode == "keyboard" && !it.isAuxiliary }

        /** Key in a subtype's extra value that names the layout, e.g. `KeyboardLayoutSet=de_qwertz`. */
        const val SUBTYPE_LAYOUT_KEY = "KeyboardLayoutSet"

        /** How long after a field starts Android's subtype is checked: past a change of it still on its way ([subtypeCheck]). */
        const val SUBTYPE_CHECK_DELAY_MS = 500L

        /** How long the emoji data stays in memory after the keyboard hides (as for the swipe model). */
        const val EMOJI_GRACE_MS = 45_000L

        /**
         * The most the screen is kept on for one dictation ("Keep the screen on while dictating"), counted from its tap however
         * often the keyboard hides and comes back: a dictation records 60 s at most and its text takes seconds, so this is only
         * a safety net against an engine that stops answering.
         */
        const val KEEP_SCREEN_MAX_MS = 180_000L

        /** How long the words of an interrupted dictation wait in memory to be written or offered ("Insert what you said"). */
        const val HELD_KEEP_MS = 5 * 60_000L

        /** How long the strip says that the words of an interrupted dictation were dropped after [HELD_KEEP_MS]. */
        const val HELD_EXPIRED_SHOWN_MS = 4_000L

        /** The most characters of the offered words shown on the strip ("Insert what you said"). */
        const val HELD_PREVIEW_CHARS = 40

        /** How long after announcing a language to the system its answers are not read as a choice made in the picker. */
        private const val ANNOUNCE_WINDOW_MS = 1500L

        /** How many fields the keyboard remembers the current clip was offered in (kind, id and app of each; no text). */
        private const val CLIP_FIELDS_KEPT = 16
    }
}
