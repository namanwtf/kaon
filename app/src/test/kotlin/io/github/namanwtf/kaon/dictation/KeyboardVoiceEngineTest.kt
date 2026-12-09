package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which engine a mic tap uses (built in, the add-on, or the setup first), and the built-in engine's own life. JVM only. */
class KeyboardVoiceEngineTest {

    // ---- the route ----

    @Test
    fun theDownloadedModelWinsAMissingModelLeadsToTheSetupAndTheAddonOnlyWhenChosenOrTheEngineIsOff() {
        var asked = 0
        val addon = { asked++; VoiceClient.Availability.AVAILABLE }
        assertEquals(VoiceRoute.BUILT_IN, chooseVoiceRoute(modelReady = true, engineAllowed = true, addonChosen = true, addon = addon))
        assertEquals(0, asked, "with the model there, the add-on is not even looked up")
        // the owner's case: the add-on is installed, the model is missing: Kaon's own setup, not the add-on
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(modelReady = false, engineAllowed = true, addonChosen = false, addon = addon))
        assertEquals(0, asked, "an add-on nobody chose is not even looked up")
        // "Use the Kaon Voice app for now" on the setup screen
        assertEquals(VoiceRoute.ADDON, chooseVoiceRoute(modelReady = false, engineAllowed = true, addonChosen = true, addon = addon))
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(false, true, true) { VoiceClient.Availability.NOT_INSTALLED }, "chosen, then uninstalled")
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(false, true, true) { VoiceClient.Availability.SIGNATURE_MISMATCH }, "an add-on with another key is never used")
        // the built-in engine is off after a crash: the add-on if there is one, otherwise the built-in route says so
        assertEquals(VoiceRoute.ADDON, chooseVoiceRoute(modelReady = true, engineAllowed = false, addonChosen = false, addon = addon))
        assertEquals(VoiceRoute.ADDON, chooseVoiceRoute(modelReady = false, engineAllowed = false, addonChosen = false, addon = addon))
        assertEquals(VoiceRoute.BUILT_IN, chooseVoiceRoute(true, false, false) { VoiceClient.Availability.NOT_INSTALLED })
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(false, false, false) { VoiceClient.Availability.NOT_INSTALLED })
    }

    private class FakeAddon : DictationEngine {
        var availability = VoiceClient.Availability.NOT_INSTALLED
        var starts = 0
        var stops = 0
        var releases = 0
        var options: DictationOptions? = null
        /** The add-on of 0.1.13 ignores the text language: false. */
        var readsTextLanguage = false
        override fun availability() = availability
        override fun readsTextLanguage() = readsTextLanguage
        override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean { starts++; this.options = options; return true }
        override fun stop() { stops++ }
        override fun release() { releases++ }
    }

    private class FakeRunning : BuiltInEngine.Running {
        var started = 0
        var stopped = 0
        var cancelled = 0
        override fun start() { started++ }
        override fun stop() { stopped++ }
        override fun cancel() { cancelled++ }
    }

    private class FakeGuard(var allowed: Boolean = true) : NeuralGuard {
        val calls = ArrayList<String>()
        override fun mayUseNeural() = allowed
        override val proven = false
        override fun beginFirstUse() { calls += "begin" }
        override fun endFirstUse(ran: Boolean) { calls += "end:$ran" }
    }

    private val posted = ArrayList<Runnable>()
    private fun drain() { while (posted.isNotEmpty()) posted.removeAt(0).run() }
    private var listener: SessionListener? = null
    private var running = FakeRunning()
    private var makeNull = false
    private val guard = FakeGuard()
    private var builtInOptions: DictationOptions? = null
    private val builtIn = BuiltInEngine(
        sessions = { o, l -> if (makeNull) null else { builtInOptions = o; listener = l; running } },
        post = { posted += it },
        guard = guard,
    )
    private val addon = FakeAddon()
    private var modelReady = false
    private var mic = true
    private var chosen = false
    private var warmed = 0
    private var quiet = true
    private val engine = KeyboardVoiceEngine(builtIn, addon, { modelReady }, { mic }, addonChosen = { chosen }, warm = { warmed++ }, quietSpeech = { quiet })

    @Test
    fun hearQuieterSpeechGoesWithEveryDictationToEitherEngine() {
        // built in: on by default, off when switched off; read on each tap
        modelReady = true
        for (q in listOf(true, false, true)) {
            quiet = q
            assertNull(engine.setupNeeded())
            assertTrue(engine.start(DictationOptions(language = "en"), object : VoiceClient.Callback {}))
            assertEquals(DictationOptions(language = "en", quietSpeech = q), builtInOptions)
            engine.release()
            listener!!.onEnded(EndReason.CANCELLED)
            drain()
        }
        // the add-on gets the same choice in its options (an add-on older than the option ignores it and keeps it on)
        modelReady = false
        addon.availability = VoiceClient.Availability.AVAILABLE
        chosen = true
        quiet = false
        assertNull(engine.setupNeeded())
        assertTrue(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(false, addon.options?.quietSpeech)
    }

    @Test
    fun withoutModelAndAddonTheSetupIsNeededAndNothingStarts() {
        assertEquals(DictationProblem.NEED_MODEL, engine.setupNeeded())
        assertEquals(VoiceRoute.NEEDS_MODEL, engine.route)
        assertFalse(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(0, addon.starts)
    }

    @Test
    fun anInstalledAddonDoesNotHideTheSetupWhileTheModelIsMissing() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        assertEquals(DictationProblem.NEED_MODEL, engine.setupNeeded())
        assertEquals(VoiceRoute.NEEDS_MODEL, engine.route)
        assertEquals(DictationAction.KAON_SETUP, DictationProblem.NEED_MODEL.action, "the tap opens Kaon's own setup")
        assertFalse(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(0, addon.starts)
    }

    @Test
    fun theAddonIsUsedWhenTheUserChoseItForNowAndItsFailuresLeadToKaonsSetup() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        chosen = true
        assertNull(engine.setupNeeded())
        assertEquals(VoiceRoute.ADDON, engine.route)
        assertTrue(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(1, addon.starts)
        engine.stop()
        assertEquals(1, addon.stops)
        assertEquals(KeyboardVoiceEngine.ADDON_TIMEOUT_MS, engine.connectTimeoutMs())
        // no answer, and every way it fails: a message whose button opens the built-in setup
        assertEquals(DictationProblem.ADDON_NO_ANSWER, engine.noAnswerProblem())
        assertEquals(DictationProblem.ADDON_MIC_SILENCED, engine.problemFor(VoiceError.MIC_SILENCED))
        for (e in listOf(VoiceError.MODEL_FAILED, VoiceError.SERVICE_DIED, VoiceError.BIND_FAILED, VoiceError.INTERNAL)) {
            assertEquals(DictationProblem.ADDON_FAILED, engine.problemFor(e), "$e")
        }
        for (p in listOf(DictationProblem.ADDON_NO_ANSWER, DictationProblem.ADDON_MIC_SILENCED, DictationProblem.ADDON_FAILED)) {
            assertEquals(DictationAction.KAON_SETUP, p.action, "$p leads to the built-in setup")
            assertFalse(p.transient, "$p stays until the user acts")
        }
        // its own setup problems keep its words and its button, as in 0.1.6
        assertEquals(DictationProblem.MIC_PERMISSION, engine.problemFor(VoiceError.MIC_PERMISSION))
        assertEquals(DictationProblem.NO_MODEL, engine.problemFor(VoiceError.NO_MODEL))
        // once the model is downloaded, the built-in engine again, whatever was chosen
        modelReady = true
        assertNull(engine.setupNeeded())
        assertEquals(VoiceRoute.BUILT_IN, engine.route)
    }

    @Test
    fun withTheEngineOffAfterACrashAnInstalledAddonIsUsedOtherwiseTheSetupSaysSo() {
        modelReady = true
        guard.allowed = false
        assertEquals(DictationProblem.ENGINE_OFF, engine.setupNeeded())
        assertEquals(DictationAction.KAON_SETUP, DictationProblem.ENGINE_OFF.action, "its button opens the setup, which has Try again")
        addon.availability = VoiceClient.Availability.AVAILABLE
        assertNull(engine.setupNeeded())
        assertEquals(VoiceRoute.ADDON, engine.route)
    }

    // ---- the Hinglish layout: which engine is asked for Latin letters ----

    /** What [DictationController] does at a tap: the route, then the style's options asked of the engine, then the start. */
    private fun tapWithTheHinglishStyle(): DictationOptions? {
        val style = HinglishVoice({ emptyMap() }, java.util.concurrent.Executor { it.run() }).style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        if (engine.setupNeeded() != null) return null
        val o = style.options(DictationOptions(language = "hi")) { engine.readsTextLanguage() }
        assertTrue(engine.start(o, object : VoiceClient.Callback {}))
        return o
    }

    @Test
    fun theBuiltInEngineIsAskedForLatinLettersEvenWithTheAddonOf0113Installed() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        addon.readsTextLanguage = false
        modelReady = true
        tapWithTheHinglishStyle()
        assertEquals(VoiceRoute.BUILT_IN, engine.route)
        assertEquals("en", builtInOptions?.language)
        assertEquals(HinglishVoice.PROMPT, builtInOptions?.prompt)
        assertEquals("hinglish", builtInOptions?.textLanguage)
        assertEquals(0, addon.starts)
    }

    @Test
    fun theAddonOf0113UsedAfterTheBuiltInEngineWasSwitchedOffGetsTheRequestOf0113() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        addon.readsTextLanguage = false
        modelReady = true
        guard.allowed = false
        tapWithTheHinglishStyle()
        assertEquals(VoiceRoute.ADDON, engine.route)
        assertEquals("hi", addon.options?.language)
        assertNull(addon.options?.prompt)
        assertNull(addon.options?.textLanguage)
        assertNull(builtInOptions)
    }

    @Test
    fun aNewerAddonUsedAfterTheBuiltInEngineWasSwitchedOffIsAskedForLatinLetters() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        addon.readsTextLanguage = true
        modelReady = true
        guard.allowed = false
        tapWithTheHinglishStyle()
        assertEquals(VoiceRoute.ADDON, engine.route)
        assertEquals("en", addon.options?.language)
        assertEquals(HinglishVoice.PROMPT, addon.options?.prompt)
        assertEquals("hinglish", addon.options?.textLanguage)
    }

    @Test
    fun warmUpIsPassedOn() {
        engine.warmUp()
        assertEquals(1, warmed)
    }

    @Test
    fun onceTheModelIsThereTheBuiltInEngineIsUsedAndTheAddonIsNot() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        modelReady = true
        assertNull(engine.setupNeeded())
        assertEquals(VoiceRoute.BUILT_IN, engine.route)
        assertTrue(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(0, addon.starts)
        assertEquals(1, running.started)
        assertEquals(KeyboardVoiceEngine.BUILT_IN_TIMEOUT_MS, engine.connectTimeoutMs())
    }

    @Test
    fun theBuiltInEngineAsksForTheMicrophoneFirstAndStaysOffAfterACrash() {
        modelReady = true
        mic = false
        assertEquals(DictationProblem.NEED_MIC, engine.setupNeeded())
        mic = true
        guard.allowed = false
        assertEquals(DictationProblem.ENGINE_OFF, engine.setupNeeded())
    }

    @Test
    fun builtInErrorsLeadToKaonsOwnSetup() {
        assertEquals(DictationProblem.NEED_MIC, KeyboardVoiceEngine.builtInProblem(VoiceError.MIC_PERMISSION, false))
        assertEquals(DictationProblem.NEED_MIC, KeyboardVoiceEngine.builtInProblem(VoiceError.MIC_FAILED, false))
        assertEquals(DictationProblem.MIC_UNAVAILABLE, KeyboardVoiceEngine.builtInProblem(VoiceError.MIC_FAILED, true))
        assertEquals(DictationProblem.MIC_SILENCED, KeyboardVoiceEngine.builtInProblem(VoiceError.MIC_SILENCED, true))
        assertEquals(DictationProblem.NEED_MODEL, KeyboardVoiceEngine.builtInProblem(VoiceError.NO_MODEL, true))
        assertEquals(DictationProblem.MODEL_DAMAGED, KeyboardVoiceEngine.builtInProblem(VoiceError.MODEL_FAILED, true))
        for (p in listOf(DictationProblem.NEED_MIC, DictationProblem.NEED_MODEL, DictationProblem.MODEL_DAMAGED, DictationProblem.ADDON_NO_ANSWER)) {
            assertEquals(DictationAction.KAON_SETUP, p.action, "$p has a button")
        }
    }

    @Test
    fun releaseStopsBoth() {
        modelReady = true
        engine.setupNeeded()
        engine.start(DictationOptions(), object : VoiceClient.Callback {})
        engine.release()
        assertEquals(1, running.cancelled)
        assertEquals(1, addon.releases)
    }

    // ---- the built-in engine ----

    private class Recorder : VoiceClient.Callback {
        val events = ArrayList<String>()
        override fun onReady() { events += "ready" }
        override fun onFinal(text: String, language: String?, utterance: Int) { events += "final:$text" }
        override fun onError(error: VoiceError, message: String?) { events += "error:$error" }
        override fun onEnded(reason: EndReason) { events += "ended:$reason" }
    }

    @Test
    fun eventsArePostedToTheMainThreadAndTheGuardBracketsTheFirstUse() {
        val r = Recorder()
        assertTrue(builtIn.start(DictationOptions(), r))
        assertTrue(guard.calls.isEmpty(), "the sentinel is written on the decode thread, right before the model loads, not on the tap")
        listener!!.onReady()
        listener!!.onModelLoading()
        assertEquals(listOf("begin"), guard.calls)
        listener!!.onFinal("Hi.", "en", 0)
        listener!!.onModelRan()
        assertTrue(r.events.isEmpty(), "nothing is delivered on the session's thread")
        listener!!.onEnded(EndReason.DONE)
        assertEquals(listOf("begin", "end:true"), guard.calls)
        drain()
        assertEquals(listOf("ready", "final:Hi.", "ended:DONE"), r.events)
        assertTrue(builtIn.start(DictationOptions(), r), "a new dictation can start after the last one ended")
    }

    @Test
    fun aDictationThatEndsBeforeAnyTranscriptionReturnedProvesNothing() {
        // stopped while the model was still loading, or no speech at all: the sentinel is cleared without proving
        builtIn.start(DictationOptions(), Recorder())
        listener!!.onModelLoading()
        listener!!.onEnded(EndReason.DONE)
        assertEquals(listOf("begin", "end:false"), guard.calls)
        guard.calls.clear()
        // ended before the model even started loading (the user tapped again at once)
        drain()
        builtIn.start(DictationOptions(), Recorder())
        listener!!.onEnded(EndReason.CANCELLED)
        assertEquals(listOf("end:false"), guard.calls, "end without begin is harmless: the guard ignores it")
    }

    @Test
    fun aNewDictationWaitsUntilTheCancelledOneHasReallyEnded() {
        modelReady = true
        assertNull(engine.setupNeeded())
        assertTrue(engine.start(DictationOptions(), Recorder()))
        val old = listener!!
        engine.release()
        // the old session is still freeing its microphone and model on its own threads
        assertTrue(builtIn.finishing)
        assertEquals(DictationProblem.STILL_FINISHING, engine.setupNeeded())
        assertTrue(DictationProblem.STILL_FINISHING.transient)
        assertEquals(DictationAction.NONE, DictationProblem.STILL_FINISHING.action)
        assertFalse(builtIn.start(DictationOptions(), Recorder()), "never two sessions (two models) at once")
        old.onEnded(EndReason.CANCELLED)
        assertFalse(builtIn.finishing)
        assertNull(engine.setupNeeded())
        assertTrue(engine.start(DictationOptions(), Recorder()))
    }

    @Test
    fun afterReleaseNothingOfTheOldDictationArrives() {
        val r = Recorder()
        builtIn.start(DictationOptions(), r)
        val old = listener!!
        builtIn.release()
        assertEquals(1, running.cancelled)
        old.onFinal("ghost", "en", 0)
        old.onEnded(EndReason.CANCELLED)
        drain()
        assertTrue(r.events.isEmpty())
        builtIn.release() // idempotent
        assertEquals(1, running.cancelled)
    }

    @Test
    fun onlyOneDictationAtATime() {
        assertTrue(builtIn.start(DictationOptions(), Recorder()))
        assertFalse(builtIn.start(DictationOptions(), Recorder()))
    }

    @Test
    fun noModelFilesMeansNoStart() {
        makeNull = true
        assertFalse(builtIn.start(DictationOptions(), Recorder()))
        assertTrue(guard.calls.isEmpty(), "no first use is counted")
    }

    @Test
    fun aSessionThatThrowsOnStartIsNotACrash() {
        val throwing = BuiltInEngine({ _, _ ->
            object : BuiltInEngine.Running {
                override fun start() = throw UnsatisfiedLinkError("no native library")
                override fun stop() {}
                override fun cancel() {}
            }
        }, { posted += it }, guard)
        assertFalse(throwing.start(DictationOptions(), Recorder()))
        assertEquals(listOf("end:false"), guard.calls, "nothing proven; any sentinel is cleared")
        assertFalse(throwing.finishing)
        assertFalse(throwing.start(DictationOptions(), Recorder()), "it can be tried again (and fails the same way)")
    }

    @Test
    fun aModelThatFailsCountsAsAFirstUseThatDidNotRun() {
        builtIn.start(DictationOptions(), Recorder())
        listener!!.onModelLoading()
        listener!!.onError(VoiceError.MODEL_FAILED, null)
        listener!!.onEnded(EndReason.ERROR)
        assertEquals(listOf("begin", "end:false"), guard.calls)
    }

    // ---- the files and the key ----

    @Test
    fun theModelFilesLiveInThePrivateFolderAndOnlyAFileWithItsPinNoteCounts() {
        val dir = Files.createTempDirectory("voice").toFile()
        val speechPin = "a".repeat(64)
        val vadPin = "b".repeat(64)
        val m = VoiceModels(dir, speechPin, vadPin)
        assertFalse(m.speechReady)
        File(dir, VoiceModels.SPEECH_FILE + ".part").writeBytes(ByteArray(10))
        assertFalse(m.speechReady, "a partial download is not a model")
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(10))
        assertFalse(m.speechReady, "a file without its pin note (written at the rename after the hash matched) is not trusted")
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText("c".repeat(64))
        assertFalse(m.speechReady, "a file verified for another pin (another Kaon version) counts as missing")
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(speechPin.uppercase() + "\n")
        assertTrue(m.speechReady)
        assertFalse(m.complete)
        File(dir, VoiceModels.VAD_FILE).writeBytes(ByteArray(3))
        File(dir, VoiceModels.VAD_FILE + VoiceModels.NOTE_SUFFIX).writeText(vadPin)
        assertTrue(m.complete)
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(0))
        assertFalse(m.speechReady, "an empty file is not a model, whatever its note says")
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(10))
        assertEquals(10L + 64 + 1 + 3 + 64 + 10, m.bytesOnDisk())
        assertTrue(m.remove())
        assertFalse(m.speechReady)
        assertEquals(0L, m.bytesOnDisk())
        assertFalse(VoiceModels(dir, "", "").speechReady, "an unpinned build trusts nothing")
        assertEquals(io.github.namanwtf.kaon.updater.VoiceModelSource.SPEECH, VoiceModels.SPEECH_FILE, "the downloader and the keyboard agree on the names")
        assertEquals(io.github.namanwtf.kaon.updater.VoiceModelSource.VAD, VoiceModels.VAD_FILE)
        assertEquals(io.github.namanwtf.kaon.updater.ModelDownloader.PIN_SUFFIX, VoiceModels.NOTE_SUFFIX, "and on the pin note")
    }

    @Test
    fun aFileTheRealDownloaderPutInPlaceIsTrustedByTheKeyboard() {
        val dir = Files.createTempDirectory("voice").toFile()
        val bytes = "model".toByteArray()
        val pin = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(bytes)
        File(dir, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(pin)
        assertTrue(io.github.namanwtf.kaon.updater.ModelDownloader.isInPlace(dir, VoiceModels.SPEECH_FILE, pin))
        assertTrue(VoiceModels(dir, pin, pin).speechReady)
    }

    @Test
    fun thePinsCompiledIntoTheAppAreTheOnesInTheRepository() {
        val pins = File(System.getProperty("user.dir")).let { if (File(it, "tools").isDirectory) it else it.parentFile }
            .resolve("tools/voice/models.sha256").readLines()
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
            .associate { line -> line.split(Regex("\\s+")).let { it[1] to it[0] } }
        assertEquals(pins[VoiceModels.SPEECH_FILE], VoiceModels.SPEECH_SHA256)
        assertEquals(pins[VoiceModels.VAD_FILE], VoiceModels.VAD_SHA256)
        assertTrue(Regex("[0-9a-f]{64}").matches(VoiceModels.SPEECH_SHA256))
    }

    @Test
    fun voiceIsOfferedWhenTheSwitchIsOnTheFieldTakesDictationAndThePhoneCanRunTheEngineNothingElse() {
        val phone = arrayOf("arm64-v8a", "armeabi-v7a", "armeabi")
        assertTrue(voiceOffered(switchOn = true, fieldAllowsDictation = true, abis = phone), "a fresh install: no model, no add-on, the key is there")
        assertFalse(voiceOffered(switchOn = false, fieldAllowsDictation = true, abis = phone), "the user's switch is off")
        assertFalse(voiceOffered(switchOn = true, fieldAllowsDictation = false, abis = phone), "a password, email or web address field")
        assertTrue(voiceOffered(true, true, arrayOf("armeabi-v7a", "armeabi")))
        assertTrue(voiceOffered(true, true, arrayOf("x86_64", "x86")))
        assertFalse(voiceOffered(true, true, arrayOf("x86")), "no native library for this phone")
        assertFalse(voiceOffered(true, true, emptyArray()))
        assertEquals(setOf("arm64-v8a", "armeabi-v7a", "x86_64"), VOICE_ABIS)
    }

    @Test
    fun theAbisOfferedAreTheOnesTheNativeLibraryIsBuiltFor() {
        val root = File(System.getProperty("user.dir")).let { if (File(it, "voiceengine").isDirectory) it else it.parentFile }
        val gradle = root.resolve("voiceengine/build.gradle.kts").readText()
        for (abi in VOICE_ABIS) assertTrue(gradle.contains("\"$abi\""), "voiceengine builds $abi")
    }
}
