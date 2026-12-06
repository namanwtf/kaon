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
    fun theDownloadedModelWinsTheAddonIsTheFallbackOtherwiseTheSetup() {
        var asked = 0
        val addon = { asked++; VoiceClient.Availability.AVAILABLE }
        assertEquals(VoiceRoute.BUILT_IN, chooseVoiceRoute(true, addon))
        assertEquals(0, asked, "with the model there, the add-on is not even looked up")
        assertEquals(VoiceRoute.ADDON, chooseVoiceRoute(false, addon))
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(false) { VoiceClient.Availability.NOT_INSTALLED })
        assertEquals(VoiceRoute.NEEDS_MODEL, chooseVoiceRoute(false) { VoiceClient.Availability.SIGNATURE_MISMATCH }, "an add-on with another key is never used")
    }

    private class FakeAddon : DictationEngine {
        var availability = VoiceClient.Availability.NOT_INSTALLED
        var starts = 0
        var stops = 0
        var releases = 0
        override fun availability() = availability
        override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean { starts++; return true }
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
    private val builtIn = BuiltInEngine(
        sessions = { _, l -> if (makeNull) null else { listener = l; running } },
        post = { posted += it },
        guard = guard,
    )
    private val addon = FakeAddon()
    private var modelReady = false
    private var mic = true
    private val engine = KeyboardVoiceEngine(builtIn, addon, { modelReady }, { mic })

    @Test
    fun withoutModelAndAddonTheSetupIsNeededAndNothingStarts() {
        assertEquals(DictationProblem.NEED_MODEL, engine.setupNeeded())
        assertEquals(VoiceRoute.NEEDS_MODEL, engine.route)
        assertFalse(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(0, addon.starts)
    }

    @Test
    fun anInstalledAddonIsStillUsedUntilTheModelIsThereAsBefore() {
        addon.availability = VoiceClient.Availability.AVAILABLE
        assertNull(engine.setupNeeded())
        assertEquals(VoiceRoute.ADDON, engine.route)
        assertTrue(engine.start(DictationOptions(), object : VoiceClient.Callback {}))
        assertEquals(1, addon.starts)
        engine.stop()
        assertEquals(1, addon.stops)
        assertEquals(KeyboardVoiceEngine.ADDON_TIMEOUT_MS, engine.connectTimeoutMs())
        assertEquals(DictationProblem.ADDON_NO_ANSWER, engine.noAnswerProblem())
        // the add-on's errors keep the add-on's words and buttons
        assertEquals(DictationProblem.MIC_PERMISSION, engine.problemFor(VoiceError.MIC_PERMISSION))
        assertEquals(DictationProblem.NO_MODEL, engine.problemFor(VoiceError.NO_MODEL))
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
        assertEquals(listOf("begin"), guard.calls)
        listener!!.onReady()
        listener!!.onFinal("Hi.", "en", 0)
        assertTrue(r.events.isEmpty(), "nothing is delivered on the session's thread")
        listener!!.onEnded(EndReason.DONE)
        assertEquals(listOf("begin", "end:true"), guard.calls)
        drain()
        assertEquals(listOf("ready", "final:Hi.", "ended:DONE"), r.events)
        assertTrue(builtIn.start(DictationOptions(), r), "a new dictation can start after the last one ended")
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
        assertEquals(listOf("begin", "end:false"), guard.calls)
        assertFalse(throwing.start(DictationOptions(), Recorder()), "it can be tried again (and fails the same way)")
    }

    @Test
    fun aModelThatFailsCountsAsAFirstUseThatDidNotRun() {
        builtIn.start(DictationOptions(), Recorder())
        listener!!.onError(VoiceError.MODEL_FAILED, null)
        listener!!.onEnded(EndReason.ERROR)
        assertEquals(listOf("begin", "end:false"), guard.calls)
    }

    // ---- the files and the key ----

    @Test
    fun theModelFilesLiveInThePrivateFolderAndOnlyAWholeFileCounts() {
        val dir = Files.createTempDirectory("voice").toFile()
        val m = VoiceModels(dir)
        assertFalse(m.speechReady)
        File(dir, VoiceModels.SPEECH_FILE + ".part").writeBytes(ByteArray(10))
        assertFalse(m.speechReady, "a partial download is not a model")
        File(dir, VoiceModels.SPEECH_FILE).writeBytes(ByteArray(10))
        assertTrue(m.speechReady)
        assertFalse(m.complete)
        File(dir, VoiceModels.VAD_FILE).writeBytes(ByteArray(3))
        assertTrue(m.complete)
        assertEquals(23L, m.bytesOnDisk())
        assertTrue(m.remove())
        assertFalse(m.speechReady)
        assertEquals(0L, m.bytesOnDisk())
        assertEquals(io.github.namanwtf.kaon.updater.VoiceModelSource.SPEECH, VoiceModels.SPEECH_FILE, "the downloader and the keyboard agree on the names")
        assertEquals(io.github.namanwtf.kaon.updater.VoiceModelSource.VAD, VoiceModels.VAD_FILE)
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
    fun theMicKeyShowsOnceVoiceTypingIsUsable() {
        var looked = 0
        assertFalse(voiceKeyWanted(false, true) { looked++; true }, "the user's switch is off")
        assertTrue(voiceKeyWanted(true, true) { looked++; true })
        assertEquals(0, looked, "no package lookup when the model is there")
        assertTrue(voiceKeyWanted(true, false) { true }, "an installed add-on, as before")
        assertFalse(voiceKeyWanted(true, false) { false }, "neither: as before, no key (setup starts from the strip or Settings)")
    }
}
