package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The input method service with the dictation wired in, on a simulated phone with a fake Kaon Voice add-on: when the mic
 * key exists, what the strip says, and that a dictation never outlives its field. (The text going into the field is
 * tested on [InputLogic]; the real microphone cannot be tested without a device.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class VoiceWiringServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val signature = "aa11bb22"
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var keyboard: KeyboardView
    private lateinit var strip: SuggestionStripView

    private fun install(pkg: String, sig: String = signature, service: Boolean = false, readsTextLanguage: Boolean = false) {
        val appInfo = ApplicationInfo().apply { packageName = pkg; uid = Process.myUid() }
        val info = PackageInfo().apply {
            packageName = pkg
            applicationInfo = appInfo
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature(sig))
            if (service) {
                // the add-on's service; one newer than 0.1.13 says that it reads the dictation's text language
                services = arrayOf(android.content.pm.ServiceInfo().apply {
                    name = VoiceProtocol.SERVICE_CLASS
                    packageName = pkg
                    applicationInfo = appInfo
                    if (readsTextLanguage) metaData = Bundle().apply { putBoolean(VoiceProtocol.META_TEXT_LANGUAGE, true) }
                })
            }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        // these tests are about the mic key on the bottom row: since the mic moved to the suggestion bar by default, that key
        // is what "Mic in the suggestion bar" off gives (SuggestionBarServiceTest covers the mic on the strip)
        KaonPrefs.from(app).stripMic = false
        // and about the words heard so far on the strip: since they go into the field by default ("Show words as I speak"),
        // the strip is what that switch off gives (VoiceWhileDictatingServiceTest covers the words in the field)
        KaonPrefs.from(app).voiceLiveInText = false
        SuggestionProviders.factory = { StubSuggestionProvider() }
        install(app.packageName)
    }

    @After
    fun tearDown() {
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    private fun startService(inputType: Int = InputType.TYPE_CLASS_TEXT): EditorInfo {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        keyboard = findView(root, KeyboardView::class.java)
        strip = findView(root, SuggestionStripView::class.java)
        return field(inputType)
    }

    private fun field(inputType: Int, fieldId: Int = 0, restarting: Boolean = false): EditorInfo {
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
        }
        attachInputConnection()
        service.onStartInputView(info, restarting)
        return info
    }

    /** The service reads `currentInputConnection`; a simulated phone has no editor, so hand it a plain connection. */
    private fun attachInputConnection() {
        val ic = android.view.inputmethod.BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && android.view.inputmethod.InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                    return
                }
            }
            c = c.superclass
        }
        error("no mInputConnection field to set")
    }

    private fun <T : View> findView(group: ViewGroup, type: Class<T>): T {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (type.isInstance(c)) return type.cast(c)!!
        }
        error("no ${type.simpleName}")
    }

    private fun hasMicKey() = keyboard.currentLayout!!.keys.any { it.type == KeyType.MIC }

    private companion object {
        val SETUP: String = io.github.namanwtf.kaon.ui.VoiceSetupActivity::class.java.name
    }

    // ---- the key ----

    @Test
    fun aFreshInstallShowsTheMicKeyAndItsFirstTapOpensTheSetup() {
        // changed on purpose (the owner's decision): no model and no add-on used to mean no key at all, so voice typing could
        // only be found in Settings; now the key is there and its first tap starts the setup (microphone, then the download)
        startService()
        assertTrue(hasMicKey(), "no model, no add-on: the key is there")
        val mic = keyboard.currentLayout!!.keys.first { it.type == KeyType.MIC }
        keyboard.listener!!.onMic()
        idle()
        assertEquals(SETUP, shadowOf(app).nextStartedActivity?.component?.className, "the first tap opens the setup")
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "nothing recorded, nothing bound")
        assertNotNull(mic)
    }

    @Test
    fun theMicKeyIsThereWithAnAddonInstalledAsBefore() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        assertTrue(hasMicKey())
    }

    @Test
    fun anInstalledAddonNobodyChoseIsNotUsedWhileTheModelIsMissingTheTapOpensKaonsSetup() {
        // the owner's own case: the add-on is installed, the built-in model is not downloaded
        withFakeAddon(chosen = false)
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice?.text)
        assertEquals("Set up", strip.voice?.actionLabel)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(SETUP, started?.component?.className)
        assertEquals("NEED_MODEL", started?.getStringExtra(io.github.namanwtf.kaon.dictation.VoiceSetupLauncher.EXTRA_REASON))
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "the add-on is not bound")
    }

    @Test
    fun anAddonThatFailsLeadsToTheBuiltInSetup() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_ERROR) { putInt(VoiceProtocol.KEY_ERROR, io.github.namanwtf.kaon.voiceclient.VoiceError.MODEL_FAILED.code) }
        idle()
        assertEquals("Kaon Voice did not work. Set up the built-in voice typing instead.", strip.voice?.text)
        assertEquals("Set up", strip.voice?.actionLabel)
        strip.onVoiceAction!!.invoke()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(SETUP, started?.component?.className)
        assertEquals("ADDON_FAILED", started?.getStringExtra(io.github.namanwtf.kaon.dictation.VoiceSetupLauncher.EXTRA_REASON))
    }

    @Test
    fun anAddonWhoseMicrophoneAndroidSilencedLeadsToTheBuiltInSetup() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_ERROR) { putInt(VoiceProtocol.KEY_ERROR, io.github.namanwtf.kaon.voiceclient.VoiceError.MIC_SILENCED.code) }
        idle()
        assertEquals("Android blocked the microphone of Kaon Voice. Set up the built-in voice typing instead.", strip.voice?.text)
        assertEquals("Set up", strip.voice?.actionLabel)
    }

    @Test
    fun anAddonSignedWithAnotherKeyStillShowsTheKeySoTheUserLearnsWhy() {
        // changed on purpose with the built-in voice typing: the tap used to say "different signing key" with "Get add-on"
        // (the add-on's download, which is no longer offered); an add-on with another key is never used, so the tap now
        // offers the built-in voice typing's setup, which opens at once
        install(VoiceProtocol.ADDON_PACKAGE, "ffee0011")
        startService()
        assertTrue(hasMicKey())
        keyboard.listener!!.onMic()
        assertNotNull(strip.voice)
        assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice!!.text)
        assertEquals("Set up", strip.voice!!.actionLabel)
        assertEquals(SETUP, shadowOf(app).nextStartedActivity?.component?.className)
    }

    // ---- built in: the first tap ----

    @Test
    fun withoutModelAndAddonTheTapSaysWhatIsMissingAndOpensTheSetup() {
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice?.text)
        assertEquals("Set up", strip.voice?.actionLabel)
        assertEquals(View.VISIBLE, strip.visibility)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(SETUP, started?.component?.className)
        assertEquals(app.packageName, started?.component?.packageName)
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "nothing recorded, nothing bound")
    }

    /** The speech model as the downloader leaves it: the file and its pin note (the pin of this build). */
    private fun putModel(): java.io.File {
        val dir = java.io.File(app.noBackupFilesDir, "voice").apply { mkdirs() }
        java.io.File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(64))
        java.io.File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(VoiceModels.SPEECH_SHA256)
        return dir
    }

    @Test
    fun withTheModelButNoMicrophonePermissionTheSetupAsksForIt() {
        val dir = putModel()
        try {
            install(VoiceProtocol.ADDON_PACKAGE)
            startService()
            assertTrue(hasMicKey())
            keyboard.listener!!.onMic()
            idle()
            assertEquals("Voice typing needs the microphone. Tap Set up.", strip.voice?.text)
            assertEquals(SETUP, shadowOf(app).nextStartedActivity?.component?.className)
            assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "with the model there, the add-on is not used")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theStripButtonOpensTheSetupAgain() {
        startService()
        keyboard.listener!!.onMic()
        idle()
        shadowOf(app).nextStartedActivity
        strip.onVoiceAction!!.invoke()
        assertEquals(SETUP, shadowOf(app).nextStartedActivity?.component?.className)
    }

    @Test
    fun aFieldThatTakesNoDictationSaysSoInsteadOfDoingNothing() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        keyboard.listener!!.onMic() // the strip's own mic button can call this anywhere
        idle()
        assertEquals("Voice typing does not work in this field.", strip.voice?.text)
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections)
    }

    @Test
    fun aModelWithoutItsPinNoteIsNotTrustedAndTheTapOpensTheSetup() {
        val dir = java.io.File(app.noBackupFilesDir, "voice").apply { mkdirs() }
        java.io.File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(64)) // e.g. left by an older build, or put there by hand
        try {
            startService()
            keyboard.listener!!.onMic()
            idle()
            assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice?.text)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aModelDownloadedMeanwhileIsUsedFromTheNextField() {
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice?.text)
        val dir = putModel()
        try {
            field(InputType.TYPE_CLASS_TEXT) // back from the setup screen: the field starts again and the model is read again
            awaitVoiceIo()
            keyboard.listener!!.onMic()
            idle()
            assertEquals("Voice typing needs the microphone. Tap Set up.", strip.voice?.text, "the model counts now; the microphone is next")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aModelDownloadedWhileTheKeyboardStaysShownIsUsedAtTheNextTap() {
        startService()
        awaitVoiceIo()
        keyboard.listener!!.onMic()
        idle()
        assertEquals("Voice typing needs its speech model, about 57 MB, once.", strip.voice?.text)
        val dir = putModel()
        try {
            // the download finished in the setup screen; the keyboard stayed on screen in the same field (no new field)
            io.github.namanwtf.kaon.updates.SpeechModelController.downloaded(app)
            keyboard.listener!!.onMic()
            idle()
            assertEquals("Voice typing needs the microphone. Tap Set up.", strip.voice?.text, "the model counts at once")
        } finally {
            dir.deleteRecursively()
            io.github.namanwtf.kaon.updates.SpeechModelController.removed()
        }
    }

    @Test
    fun aTapThatWouldAskForTheModelLooksOnceMoreFirst() {
        startService()
        awaitVoiceIo()
        val dir = putModel() // there now, but the field started before it was (and nothing reported it in this process)
        try {
            keyboard.listener!!.onMic()
            idle()
            assertEquals("Voice typing needs the microphone. Tap Set up.", strip.voice?.text)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The model's presence is read on the voice I/O thread when a field starts; wait for that read. */
    private fun awaitVoiceIo() {
        val done = java.util.concurrent.CountDownLatch(1)
        io.github.namanwtf.kaon.dictation.VoiceReadiness.IO.execute { done.countDown() }
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun theSettingSwitchesTheKeyOffAndOn() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        val prefs = KaonPrefs.from(app)
        prefs.voiceKey = false
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(hasMicKey())
        prefs.voiceKey = true
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(hasMicKey())
    }

    @Test
    fun noMicKeyInPasswordEmailUrlAndNumberFields() {
        install(VoiceProtocol.ADDON_PACKAGE)
        startService()
        for ((name, type) in mapOf(
            "password" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "url" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "number" to InputType.TYPE_CLASS_NUMBER,
            "phone" to InputType.TYPE_CLASS_PHONE,
        )) {
            field(type)
            assertFalse(hasMicKey(), name)
        }
        field(InputType.TYPE_CLASS_TEXT)
        assertTrue(hasMicKey(), "and it is back in a plain field")
    }

    // ---- a dictation, with a fake add-on service ----

    private class FakeAddon {
        var client: Messenger? = null
        val received = ArrayList<Int>()
        var startOptions: Bundle? = null
        val binder = Messenger(Handler(Looper.getMainLooper()) { msg ->
            received += msg.what
            if (msg.what == VoiceProtocol.MSG_START) {
                client = msg.replyTo
                startOptions = Bundle(msg.data)
            }
            true
        }).binder

        fun send(what: Int, fill: Bundle.() -> Unit = {}) {
            val m = Message.obtain(null, what)
            m.data = Bundle().apply(fill)
            client!!.send(m)
        }
    }

    /**
     * An add-on that answers. Changed on purpose: while the model is missing the add-on is used only when the user chose
     * "Use the Kaon Voice app for now" ([chosen]); before, an installed add-on was always used then.
     */
    private fun withFakeAddon(chosen: Boolean = true, readsTextLanguage: Boolean = false): FakeAddon {
        KaonPrefs.from(app).voiceUseAddon = chosen
        install(VoiceProtocol.ADDON_PACKAGE, service = true, readsTextLanguage = readsTextLanguage)
        val fake = FakeAddon()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.SERVICE_CLASS), fake.binder)
        return fake
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    @Test
    fun tappingTheKeyStartsListeningAndTheStripShowsIt() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertTrue(VoiceProtocol.MSG_START in addon.received)
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertEquals("Listening\u2026", strip.voice?.text)
        assertEquals(View.VISIBLE, strip.visibility, "the strip shows even where suggestions are off")

        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "hello wor") }
        idle()
        assertEquals("hello wor", strip.voice?.text)
        assertTrue(strip.voice!!.transcript)
    }

    @Test
    fun aLanguageWhosePackIsMissingChosenDuringADictationDoesNotCoverIt() {
        io.github.namanwtf.kaon.directboot.AppStorage.prefs(app, PackNotice.FILE).edit().clear().commit()
        io.github.namanwtf.kaon.langpacks.LanguagePacks.changed()
        val prefs = KaonPrefs.from(app)
        prefs.enabledLayouts = listOf("en_qwerty", "bn_translit_qwerty")
        prefs.currentLayout = "en_qwerty"
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertEquals("Listening\u2026", strip.voice?.text)
        // the settings app (or the globe key) switches to the layout whose pack is not on the phone
        prefs.currentLayout = "bn_translit_qwerty"
        idle()
        assertEquals("bn_translit_qwerty", keyboard.currentLayout!!.id)
        assertEquals("Listening\u2026", strip.voice?.text, "the dictation's status stays; no notice over it")
        assertTrue(io.github.namanwtf.kaon.directboot.AppStorage.prefs(app, PackNotice.FILE).all.isEmpty(), "and not counted as shown")
    }

    // ---- the Hinglish layout: the service hands the dictation its style (HinglishVoice) ----

    private fun hinglish(latin: Boolean = true) {
        val prefs = KaonPrefs.from(app)
        prefs.enabledLayouts = listOf("hi_latn_qwerty")
        prefs.currentLayout = "hi_latn_qwerty"
        prefs.voiceHindiLatin = latin
    }

    private fun startOptionsOfATap(addon: FakeAddon): Bundle {
        startService()
        keyboard.listener!!.onMic()
        idle()
        return assertNotNull(addon.startOptions, "the add-on got no start")
    }

    @Test
    fun onTheHinglishLayoutAnAddonThatReadsTheTextLanguageIsAskedForLatinLetters() {
        hinglish()
        val addon = withFakeAddon(readsTextLanguage = true)
        val o = startOptionsOfATap(addon)
        assertEquals("en", o.getString(VoiceProtocol.KEY_LANGUAGE))
        assertEquals(io.github.namanwtf.kaon.dictation.HinglishVoice.PROMPT, o.getString(VoiceProtocol.KEY_PROMPT))
        assertEquals("hinglish", o.getString(VoiceProtocol.KEY_TEXT_LANGUAGE))
        addon.send(VoiceProtocol.EVT_READY)
        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "\u0915\u0932 \u092E\u093F\u0932\u0924\u0947") }
        idle()
        assertEquals("Kal milte", strip.voice?.text, "Devanagari that still comes is shown in Latin letters")
    }

    @Test
    fun onTheHinglishLayoutTheAddonOf0113GetsTheRequestOf0113() {
        hinglish()
        val addon = withFakeAddon(readsTextLanguage = false)
        val o = startOptionsOfATap(addon)
        assertEquals("hi", o.getString(VoiceProtocol.KEY_LANGUAGE))
        assertNull(o.getString(VoiceProtocol.KEY_PROMPT))
        assertFalse(o.containsKey(VoiceProtocol.KEY_TEXT_LANGUAGE))
        addon.send(VoiceProtocol.EVT_READY)
        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "\u0915\u0932 \u092E\u093F\u0932\u0924\u0947") }
        idle()
        assertEquals("Kal milte", strip.voice?.text, "the text is still written in Latin letters")
    }

    @Test
    fun withDevanagariChosenTheHinglishLayoutDictatesAs0113() {
        hinglish(latin = false)
        val addon = withFakeAddon(readsTextLanguage = true)
        val o = startOptionsOfATap(addon)
        assertEquals("hi", o.getString(VoiceProtocol.KEY_LANGUAGE))
        assertNull(o.getString(VoiceProtocol.KEY_PROMPT))
        assertFalse(o.containsKey(VoiceProtocol.KEY_TEXT_LANGUAGE))
        addon.send(VoiceProtocol.EVT_READY)
        addon.send(VoiceProtocol.EVT_PARTIAL) { putString(VoiceProtocol.KEY_TEXT, "\u0915\u0932") }
        idle()
        assertEquals("\u0915\u0932", strip.voice?.text)
    }

    @Test
    fun anotherLayoutDictatesAs0113WhateverTheHindiChoice() {
        val addon = withFakeAddon(readsTextLanguage = true)
        val o = startOptionsOfATap(addon)
        assertEquals("en", o.getString(VoiceProtocol.KEY_LANGUAGE))
        assertNull(o.getString(VoiceProtocol.KEY_PROMPT))
        assertFalse(o.containsKey(VoiceProtocol.KEY_TEXT_LANGUAGE))
    }

    @Test
    fun thePromptComingBackOnTheHinglishLayoutTypesNothingAndSaysNothingWasHeard() {
        hinglish()
        val addon = withFakeAddon(readsTextLanguage = true)
        startOptionsOfATap(addon)
        addon.send(VoiceProtocol.EVT_READY)
        addon.send(VoiceProtocol.EVT_FINAL) {
            putString(VoiceProtocol.KEY_TEXT, "Hindi ke words Roman spelling mein, English ke words English spelling mein.")
        }
        addon.send(VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, 0) }
        idle()
        assertNotNull(strip.voice, "the strip says why nothing was typed")
        assertEquals(service.getString(io.github.namanwtf.kaon.R.string.voice_problem_no_speech), strip.voice?.text)
    }

    @Test
    fun theSecondTapStopsAndTheEndRemovesTheStatus() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        keyboard.listener!!.onMic()
        idle()
        assertTrue(VoiceProtocol.MSG_STOP in addon.received)
        assertEquals("Writing it down\u2026", strip.voice?.text)
        addon.send(VoiceProtocol.EVT_FINAL) { putString(VoiceProtocol.KEY_TEXT, "Hello there.") }
        addon.send(VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, 0) }
        idle()
        assertNull(strip.voice)
    }

    @Test
    fun aMicrophonePermissionProblemOffersTheAddonSetup() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_ERROR) { putInt(VoiceProtocol.KEY_ERROR, 11) }
        idle()
        assertEquals("Allow the microphone in Kaon Voice.", strip.voice?.text)
        assertEquals("Open", strip.voice?.actionLabel)
    }

    @Test
    fun aDictationNeverOutlivesItsFieldOrTheKeyboardWindow() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertNotNull(strip.voice)

        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) // a new field starts
        idle()
        assertNull(strip.voice, "the dictation was cancelled by the new field")
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received, "and the add-on was told to stop recording")

        field(InputType.TYPE_CLASS_TEXT)
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        service.onWindowHidden()
        idle()
        assertNull(strip.voice, "hiding the keyboard stops it")
    }

    @Test
    fun theScreenGoingOffStopsTheMicrophoneAndWritesNothing() {
        // "Keep what I said if dictation is interrupted" off: 0.1.32 (on: VoiceWhileDictatingServiceTest)
        KaonPrefs.from(app).voiceKeepInterrupted = false
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        // the screen really went off (the phone is no longer interactive): checked once more 300 ms later, then stopped.
        // (0.1.7 bug hunt: the report alone no longer stops it, see the fold case below.)
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        (root as io.github.namanwtf.kaon.keyboard.BigScreenFrame).onScreenStateChanged(View.SCREEN_STATE_OFF)
        idle()
        assertNotNull(strip.voice, "not before the report was confirmed")
        idleFor(io.github.namanwtf.kaon.keyboard.BigScreenFrame.SCREEN_OFF_CONFIRM_MS)
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aDisplayThatReportsOffForAMomentDuringAFoldKeepsTheDictation() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        val frame = root as io.github.namanwtf.kaon.keyboard.BigScreenFrame
        // a foldable moving to its other display: "off" for a moment while the phone stays interactive
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(true)
        frame.onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(io.github.namanwtf.kaon.keyboard.BigScreenFrame.SCREEN_OFF_CONFIRM_MS + 100)
        assertNotNull(strip.voice, "the dictation goes on")
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received)
        // and "off" followed by "on" within the moment drops the check, even if the phone was briefly not interactive
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(false)
        frame.onScreenStateChanged(View.SCREEN_STATE_OFF)
        idleFor(100)
        frame.onScreenStateChanged(View.SCREEN_STATE_ON)
        idleFor(io.github.namanwtf.kaon.keyboard.BigScreenFrame.SCREEN_OFF_CONFIRM_MS + 100)
        assertNotNull(strip.voice)
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aFoldOrUnfoldKeepsTheDictationGoingAndTheWordsArrive() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        val folded = android.content.res.Configuration(app.resources.configuration).apply { screenWidthDp = 600; smallestScreenWidthDp = 600 }
        service.onConfigurationChanged(folded)
        idle()
        assertFalse(VoiceProtocol.MSG_STOP in addon.received || VoiceProtocol.MSG_CANCEL in addon.received, "a fold does not end it (as in 0.1.6)")
        // the system rebuilds the window: the new strip shows the running dictation at once
        root = service.onCreateInputView() as ViewGroup
        keyboard = findView(root, KeyboardView::class.java)
        strip = findView(root, SuggestionStripView::class.java)
        assertNotNull(strip.voice)
        addon.send(VoiceProtocol.EVT_FINAL) { putString(VoiceProtocol.KEY_TEXT, "Folded.") }
        addon.send(VoiceProtocol.EVT_ENDED) { putInt(VoiceProtocol.KEY_REASON, 0) }
        idle()
        assertNull(strip.voice)
    }

    @Test
    fun anAddonThatNeverAnswersIsGivenUpWithAMessage() {
        KaonPrefs.from(app).voiceUseAddon = true
        install(VoiceProtocol.ADDON_PACKAGE)
        // a binder that takes the messages and never answers (a vendor block, or a caller the add-on does not trust)
        val silent = Messenger(Handler(Looper.getMainLooper()) { true }).binder
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.SERVICE_CLASS), silent)
        startService()
        keyboard.listener!!.onMic()
        idle()
        assertEquals("Starting the microphone\u2026", strip.voice?.text)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(9))
        assertEquals("Kaon Voice did not answer. Set up the built-in voice typing instead.", strip.voice?.text)
        assertEquals("Set up", strip.voice?.actionLabel)
    }

    @Test
    fun typingWhileListeningCancelsTheDictation() {
        val addon = withFakeAddon()
        startService()
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        keyboard.listener!!.onText("a", keyboard.currentLayout!!.keys.first { it.type == KeyType.LETTER }, false)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun theKeyboardNeverRecordsOnItsOwn() {
        withFakeAddon()
        startService()
        idle()
        assertEquals(emptyList(), shadowOf(app).boundServiceConnections, "nothing is bound until the user taps the mic key")
    }

    private fun listenInField(addon: FakeAddon, fieldId: Int) {
        startService()
        field(InputType.TYPE_CLASS_TEXT, fieldId)
        keyboard.listener!!.onMic()
        idle()
        addon.send(VoiceProtocol.EVT_READY)
        idle()
        assertNotNull(strip.voice)
    }

    @Test
    fun aRestartOfTheSameFieldKeepsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 7, restarting = true)
        idle()
        assertNotNull(strip.voice, "the app only re-read its state")
        assertFalse(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aRestartInAnotherFieldIdCancelsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT, fieldId = 8, restarting = true)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }

    @Test
    fun aRestartWithAnotherInputTypeCancelsTheDictation() {
        val addon = withFakeAddon()
        listenInField(addon, fieldId = 7)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, fieldId = 7, restarting = true)
        idle()
        assertNull(strip.voice)
        assertTrue(VoiceProtocol.MSG_CANCEL in addon.received)
    }
}
