package io.github.namanwtf.kaon.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.VoiceEngineGuard
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.stats.TypingStats
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.KaonUiHooks
import io.github.namanwtf.kaon.ui.state.NoUpdates
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.updates.DownloadsList
import io.github.namanwtf.kaon.updates.LanguagePacksController
import io.github.namanwtf.kaon.updates.SpeechModelController
import io.github.namanwtf.kaon.updates.TranslationModelsController
import io.github.namanwtf.kaon.updates.UpdateController

/**
 * The launcher screen and the keyboard's settings entry. Opens straight into Compose: preferences are plain
 * SharedPreferences (already in memory after the first read), the keyboard layouts are only read when a screen that
 * needs them opens, and the system state (is Kaon on, is it selected) is two cheap settings reads.
 */
class SettingsActivity : ComponentActivity(), PlatformActions {

    private val prefs by lazy { KaonPrefs.from(this) }
    private val uiPrefs by lazy { UiPrefs.from(this) }
    private val voice by lazy { KaonUiHooks.voiceAddon(this) }
    private val learned by lazy { KaonUiHooks.learnedData(this) }
    private val stats by lazy { TypingStats.get(this) }

    // The updater: created here, by the settings app, and nowhere else (the keyboard service never touches it). It does nothing
    // until a tap, or until onCreate below if the user switched "check when settings open" on.
    private val updates by lazy { UpdateController.get(this) }

    // The same for the Kaon Voice add-on (Settings, Voice typing): its own controller, work folder and installer session. It does
    // nothing until a tap on "Download add-on" or "Check for add-on update".
    private val addonInstall by lazy { UpdateController.addon(this) }

    private val installedHook: () -> Unit = {
        voiceState = voice.state()
        voice.refresh { voiceState = voice.state() }
    }

    // voice typing built in: the speech model's one-time download (nothing happens until a tap) and the microphone permission
    private val speech by lazy { SpeechModelController.get(this) }
    private val accurateVoice by lazy { SpeechModelController.accurate(this) }

    /** "Voice packs" for the languages the user enabled (read by the voice screen; the catalog is read once per process). */
    private fun voicePacks(): io.github.namanwtf.kaon.ui.state.VoicePacks {
        val catalog = io.github.namanwtf.kaon.dictation.SpeechPackCatalog.of(this)
        if (!catalog.offered) return io.github.namanwtf.kaon.ui.state.VoicePacks.NONE
        val packs = io.github.namanwtf.kaon.dictation.SpeechPacks(this)
        val languages = io.github.namanwtf.kaon.ui.state.VoicePacks.languagesOf(prefs.enabledLayouts, ::layoutLocale)
        val (served, whisper) = io.github.namanwtf.kaon.ui.state.VoicePacks.plan(languages, catalog)
        val offers = served.mapNotNull { (pack, langs) ->
            val files = packs.filesFor(pack, catalog).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            io.github.namanwtf.kaon.ui.state.VoicePackOffer(
                pack = pack,
                languages = langs,
                megabytes = ((files.sumOf { it.localBytes } + (1 shl 19)) shr 20).toInt(),
                files = files.map { io.github.namanwtf.kaon.ui.state.ReleaseFile(it.name, catalog.tag) },
                host = io.github.namanwtf.kaon.updates.SpeechPackController.get(this, pack),
            )
        }
        return io.github.namanwtf.kaon.ui.state.VoicePacks(offers, whisper)
    }

    /** The `locale:` of a layout's file ("sr-Latn-RS"), null when it is not one of the app's layouts. */
    private fun layoutLocale(id: String): String? = io.github.namanwtf.kaon.ui.state.layoutLocaleOf(this, id)
    private var micGranted by mutableStateOf(false)
    private var voiceEngineOff by mutableStateOf(false)

    /** The keyboard's notice asked to download the pack of this layout (ime/PackNotice); shown once by Settings, Languages. */
    private var packRequest by mutableStateOf<String?>(null)

    private var imeStatus by mutableStateOf(ImeStatus.NONE)
    private var voiceState by mutableStateOf(VoiceAddonState.NOT_INSTALLED)

    /** Kaon's texts in the user's language while a translation is on the phone (langpacks/UiPacks); else Android's own. */
    private var uiResources: android.content.res.Resources? = null
    private val uiSeen = io.github.namanwtf.kaon.langpacks.UiPacks.version

    override fun getResources(): android.content.res.Resources {
        val base = super.getResources()
        return io.github.namanwtf.kaon.langpacks.UiPacks.resources(this, base, uiResources).also { if (it !== base) uiResources = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs.migrate() // settings stored by an older version, brought up to date once (before anything shows them)
        enableEdgeToEdge()
        refreshState()
        if (savedInstanceState == null) packRequest = packRequestOf(intent)
        setContent {
            io.github.namanwtf.kaon.ui.screens.TranslatedDirection {
            SettingsApp(
                prefs = prefs,
                uiPrefs = uiPrefs,
                imeStatus = imeStatus,
                voiceState = voiceState,
                voice = voice,
                learned = learned,
                // the offline edition says so wherever the version is shown (Home, About, Updates)
                versionName = if (Edition.OFFLINE) getString(io.github.namanwtf.kaon.ui.screens.OfflineWords.version, BuildConfig.VERSION_NAME) else BuildConfig.VERSION_NAME,
                platform = this,
                // the offline edition has no update check and downloads no add-on: nothing of the updater's flow is made
                updates = if (Edition.OFFLINE) NoUpdates else updates,
                addonInstall = if (Edition.OFFLINE) NoUpdates else addonInstall,
                stats = stats,
                builtInVoice = BuiltInVoice(
                    speech = speech,
                    micGranted = micGranted,
                    onAllowMic = { launch(Intent(this, VoiceSetupActivity::class.java)) },
                    onUninstallAddon = { voice.appInfoIntent()?.let(::launch) },
                    engineOff = voiceEngineOff,
                    onRetryEngine = {
                        VoiceEngineGuard.reset(this)
                        voiceEngineOff = false
                    },
                    accurate = accurateVoice,
                    packs = ::voicePacks,
                ),
                translation = { TranslationModelsController.get(this) },
                writingHelp = { io.github.namanwtf.kaon.updates.WritingHelpController.get(this) },
                stickers = { io.github.namanwtf.kaon.updates.StickersController.get(this) },
                languagePacks = { LanguagePacksController.get(this) },
                predictionPacks = { LanguagePacksController.predictions(this) },
                emojiPacks = { LanguagePacksController.emoji(this) },
                downloads = { DownloadsList(this, speech) },
                packRequest = packRequest,
                onPackRequestShown = { packRequest = null },
                uiPacks = { LanguagePacksController.ui(this) },
            )
            }
        }
        // when Android reports that the add-on is installed, read its state again at once (it asks the add-on about its microphone
        // permission and model), so the screen goes on to "open the add-on once" without a restart; the activity can be recreated
        // (fold, rotation), so the hook is set here and cleared in onDestroy
        addonInstall.onInstalled = installedHook
        addonInstall.cleanLeftovers()
        // Leftovers of an earlier update are removed at every start, also when Android restored the screen after the process
        // had been killed (it does nothing while a download or an install of this process is under way). The opt-in check
        // runs only for a fresh start from the launcher or the system's keyboard settings entry (action MAIN), not after a
        // rotation or a restore, and not when another app starts this activity with some other intent. SettingsActivity is
        // exported, so any app can still start it with a MAIN intent: that triggers at most one check, with the switch on.
        updates.cleanLeftovers()
        // the offline edition never checks (a switch left on by the standard edition before a switch of editions does nothing)
        if (!Edition.OFFLINE) updates.checkOnOpenIfEnabled(intent?.action, restored = savedInstanceState != null)
    }

    // the settings already open: the keyboard's notice brings them to the front with its request
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        packRequestOf(intent)?.let { packRequest = it }
    }

    /** A layout that needs a language pack, named by the keyboard's notice; anything else (any app can start this) is ignored. */
    private fun packRequestOf(intent: Intent?): String? {
        val layout = intent?.getStringExtra(EXTRA_PACK_FOR_LAYOUT) ?: return null
        return layout.takeIf { runCatching { io.github.namanwtf.kaon.langpacks.LanguagePacks.catalog(this).packOf(it) != null }.getOrDefault(false) }
    }

    // The state can only change while the user is in the system settings or the picker, i.e. while this screen is
    // paused or without window focus: read it when it comes back. No polling, no broadcast receivers.
    override fun onResume() {
        super.onResume()
        // a translation came, went or was chosen ("Kaon's language", Settings, Languages): the screens show it at once
        io.github.namanwtf.kaon.langpacks.UiPacks.onChange = { runOnUiThread { uiChanged() } }
        uiChanged()
        refreshState()
        // the add-on's own state (microphone, model) is only known by asking it: once per visit, answered in a moment
        voice.refresh { voiceState = voice.state() }
    }

    override fun onPause() {
        io.github.namanwtf.kaon.langpacks.UiPacks.onChange = null
        super.onPause()
    }

    private fun uiChanged() {
        if (!isFinishing && !isDestroyed && io.github.namanwtf.kaon.langpacks.UiPacks.version != uiSeen) recreate()
    }

    override fun onDestroy() {
        addonInstall.clearInstalledHook(installedHook) // not a newer activity's hook, if it was set first
        voice.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshState()
    }

    private fun refreshState() {
        // Settings.Secure.ENABLED_INPUT_METHODS throws a SecurityException for apps targeting Android 14 or later (found by
        // the emulator tests: the settings app crashed on launch), so the enabled keyboards come from the input method manager.
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val enabled = manager?.enabledInputMethodList?.map { it.id }.orEmpty()
        val default = try {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        } catch (_: SecurityException) {
            null
        }
        val status = ImeStatus.evaluate(enabled, default, packageName)
        if (status != imeStatus) imeStatus = status
        val v = voice.state()
        if (v != voiceState) voiceState = v
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (mic != micGranted) micGranted = mic
        val off = VoiceEngineGuard.isOff(this)
        if (off != voiceEngineOff) voiceEngineOff = off
        speech.refresh()
        accurateVoice.refresh()
    }

    override fun openImeSettings() {
        launch(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    override fun showImePicker() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
    }

    override fun openUrl(url: String) {
        launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    override fun startIntent(intent: Intent) {
        launch(intent)
    }

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.ui_error_no_app, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        /** The layout whose language pack the keyboard's notice offers (a layout id of the packs' catalog; anything else is ignored). */
        const val EXTRA_PACK_FOR_LAYOUT = io.github.namanwtf.kaon.ime.PackNotice.EXTRA_LAYOUT
    }
}
