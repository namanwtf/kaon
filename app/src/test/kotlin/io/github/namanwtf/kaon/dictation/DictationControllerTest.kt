package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceClient
import io.github.namanwtf.kaon.voiceclient.VoiceError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dictation state machine on the JVM: a fake add-on connection, a fake keyboard and a fake clock. */
class DictationControllerTest {

    private class FakeEngine : DictationEngine {
        var availability = VoiceClient.Availability.AVAILABLE
        var acceptStart = true
        var callback: VoiceClient.Callback? = null
        var options: DictationOptions? = null
        var starts = 0
        var stops = 0
        var releases = 0
        var setup: DictationProblem? = null
        var timeoutMs = 0L
        var noAnswer = DictationProblem.FAILED
        var readsTextLanguage = true
        var finishMs = DictationController.ENGINE_FINISH_MS
        override fun finishTimeoutMs() = finishMs

        override fun availability() = availability
        override fun setupNeeded() = setup
        override fun connectTimeoutMs() = timeoutMs
        override fun noAnswerProblem() = noAnswer
        override fun readsTextLanguage() = readsTextLanguage
        override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean {
            starts++
            this.options = options
            this.callback = callback
            return acceptStart
        }
        override fun stop() { stops++ }
        override fun release() { releases++ }
    }

    private class FakeHost : DictationHost {
        var allowed = true
        var language = "en"
        var live = true
        var insertResult = true
        val inserted = ArrayList<Pair<String, String?>>()
        val changes = ArrayList<DictationUi>()
        val levels = ArrayList<Float>()
        override fun canDictate() = allowed
        override fun language() = language
        override fun livePartials() = live
        var inField = false
        val previews = ArrayList<String>()
        override fun previewInField() = inField
        override fun preview(text: String) { previews += text }
        override fun insert(text: String, language: String?): Boolean { inserted += text to language; return insertResult }
        val interrupted = ArrayList<Pair<String, String?>>()
        override fun insertInterrupted(text: String, language: String?): Boolean { interrupted += text to language; return true }
        var backgroundChanges = 0
        override fun onBackgroundChanged() { backgroundChanges++ }
        override fun onChanged(ui: DictationUi) { changes += ui }
        override fun onLevel(level: Float) { levels += level }
        val setups = ArrayList<DictationProblem>()
        override fun openVoiceSetup(problem: DictationProblem): Boolean { setups += problem; return true }
        var style: DictationStyle = DictationStyle.PLAIN
        var styles = 0
        override fun style(): DictationStyle { styles++; return style }
    }

    private class FakeTimer : DictationTimer {
        val pending = LinkedHashMap<Runnable, Long>()
        override fun postDelayed(delayMs: Long, task: Runnable) { pending[task] = delayMs }
        override fun cancel(task: Runnable) { pending.remove(task) }
        fun fire() { val t = pending.keys.toList(); pending.clear(); t.forEach { it.run() } }
    }

    private val engine = FakeEngine()
    private val host = FakeHost()
    private val timer = FakeTimer()
    private val controller = DictationController(engine, host, timer)

    private val cb get() = engine.callback!!
    private val phase get() = controller.ui.phase

    private fun listening() {
        controller.onMicTapped()
        cb.onReady()
        assertEquals(DictationPhase.LISTENING, phase)
    }

    // ---- the happy path ----

    @Test
    fun aTapStartsAndTheAddonReadyEventStartsListening() {
        assertEquals(DictationPhase.IDLE, phase)
        controller.onMicTapped()
        assertEquals(DictationPhase.CONNECTING, phase)
        assertEquals(1, engine.starts)
        cb.onReady()
        assertEquals(DictationPhase.LISTENING, phase)
    }

    @Test
    fun theOptionsFollowTheKeyboardAndAskForOneUtterance() {
        host.language = "hi"
        host.live = false
        controller.onMicTapped()
        val o = engine.options!!
        assertEquals("hi", o.language)
        assertFalse(o.partials)
        assertFalse(o.continuous)
        assertEquals(DictationController.MAX_SECONDS, o.maxSeconds)
    }

    /**
     * A style (the Hinglish layout's) that asks for English with a prompt, only from an engine that reads the text language,
     * and writes the text in capitals, to be seen.
     */
    private class ShoutingStyle : DictationStyle {
        var finals = 0
        var partials = 0
        override fun options(base: DictationOptions, readsTextLanguage: () -> Boolean) =
            if (readsTextLanguage()) base.copy(language = "en", prompt = "p", textLanguage = "hinglish") else base
        override fun text(transcript: String, final: Boolean): String {
            if (final) finals++ else partials++
            return if (transcript == "drop" && final) "" else transcript.uppercase()
        }
    }

    @Test
    fun withoutAStyleTheOptionsAndTheTextAreAsBefore() {
        host.language = "hi"
        listening()
        val o = engine.options!!
        assertEquals("hi", o.language)
        assertNull(o.prompt)
        assertNull(o.textLanguage)
        cb.onPartial("कल मिलते")
        assertEquals("कल मिलते", controller.ui.partial)
        cb.onFinal("कल मिलते हैं।", "hi", 0)
        assertEquals(listOf<Pair<String, String?>>("कल मिलते हैं।" to "hi"), host.inserted)
    }

    @Test
    fun theStyleShapesTheOptionsThePartialsAndTheFinal() {
        host.language = "hi"
        host.style = ShoutingStyle()
        listening()
        val o = engine.options!!
        assertEquals("en", o.language)
        assertEquals("p", o.prompt)
        assertEquals("hinglish", o.textLanguage)
        assertEquals(DictationController.MAX_SECONDS, o.maxSeconds)
        assertFalse(o.continuous)
        cb.onPartial("kal milte")
        assertEquals("KAL MILTE", controller.ui.partial)
        cb.onFinal("kal milte hain.", "en", 0)
        assertEquals(listOf<Pair<String, String?>>("KAL MILTE HAIN." to "en"), host.inserted)
    }

    @Test
    fun aFinalTheStyleDropsInsertsNothingAndTheStripSaysNothingWasHeard() {
        host.style = ShoutingStyle()
        listening()
        cb.onFinal("drop", "en", 0)
        assertTrue(host.inserted.isEmpty())
        cb.onEnded(EndReason.DONE)
        assertEquals(DictationPhase.ERROR, controller.ui.phase)
        assertEquals(DictationProblem.NO_SPEECH, controller.ui.problem)
    }

    @Test
    fun aDroppedFinalAtTheTimeLimitAlsoSaysNothingWasHeard() {
        host.style = ShoutingStyle()
        listening()
        cb.onFinal("drop", "en", 0)
        cb.onEnded(EndReason.MAX_DURATION)
        assertEquals(DictationProblem.NO_SPEECH, controller.ui.problem)
    }

    @Test
    fun thePartialsAndTheFinalAreToldApart() {
        val style = ShoutingStyle()
        host.style = style
        listening()
        cb.onPartial("drop")
        assertEquals("DROP", controller.ui.partial, "only a final can be dropped")
        cb.onFinal("kal", "en", 0)
        assertEquals(1, style.partials)
        assertEquals(1, style.finals)
    }

    @Test
    fun aFinalThatIsInsertedEndsAsBefore() {
        host.style = ShoutingStyle()
        listening()
        cb.onFinal("kal", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertEquals(DictationUi.IDLE, controller.ui)
    }

    @Test
    fun theStyleIsToldWhetherTheEngineReadsTheTextLanguage() {
        // an engine that ignores it (the add-on of 0.1.13): the request of 0.1.13, the text still styled
        host.language = "hi"
        host.style = ShoutingStyle()
        engine.readsTextLanguage = false
        listening()
        val o = engine.options!!
        assertEquals("hi", o.language)
        assertNull(o.prompt)
        assertNull(o.textLanguage)
        cb.onFinal("kal", "hi", 0)
        assertEquals("KAL", host.inserted.single().first)
    }

    @Test
    fun theStyleIsTakenOnceAtTheTap() {
        listening()
        assertEquals(1, host.styles)
        host.style = ShoutingStyle() // the layout changed during the dictation
        cb.onPartial("kal")
        cb.onFinal("kal", "hi", 0)
        assertEquals("kal", host.inserted.single().first)
        assertEquals(1, host.styles)
    }

    @Test
    fun partialsAreShownAndTheFinalIsInsertedOnce() {
        listening()
        cb.onSpeechStarted()
        assertTrue(controller.ui.speaking)
        cb.onPartial("hello wor")
        assertEquals("hello wor", controller.ui.partial)
        cb.onPartial("hello world")
        cb.onFinal("Hello world.", "en", 0)
        assertEquals(listOf<Pair<String, String?>>("Hello world." to "en"), host.inserted)
        assertEquals("", controller.ui.partial)
        cb.onEnded(EndReason.DONE)
        assertEquals(DictationUi.IDLE, controller.ui)
    }

    @Test
    fun aSecondTapStopsAndWorkingFollowsUntilTheFinalArrives() {
        listening()
        cb.onPartial("so")
        controller.onMicTapped()
        assertEquals(DictationPhase.WORKING, phase)
        assertEquals(1, engine.stops)
        assertEquals("so", controller.ui.partial) // the last words stay on the strip while it works
        cb.onFinal("So.", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertEquals(listOf<Pair<String, String?>>("So." to "en"), host.inserted)
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun aTapWhileWorkingThrowsTheDictationAwayAndFreesTheClient() {
        listening()
        controller.onMicTapped() // stop
        val releasesBefore = engine.releases
        controller.onMicTapped() // cancel
        assertEquals(DictationPhase.IDLE, phase)
        assertTrue(engine.releases > releasesBefore)
        cb.onFinal("late words", "en", 0) // a late answer of the cancelled dictation
        assertTrue(host.inserted.isEmpty(), "nothing is written after a cancel")
    }

    @Test
    fun aTapWhileConnectingCancels() {
        controller.onMicTapped()
        controller.onMicTapped()
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun aBlankFinalInsertsNothing() {
        listening()
        cb.onFinal("   ", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertTrue(host.inserted.isEmpty())
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun levelsAreForwardedOnlyWhileListeningAndClamped() {
        controller.onMicTapped()
        cb.onLevel(0.5f) // still connecting
        assertTrue(host.levels.isEmpty())
        cb.onReady()
        cb.onLevel(0.5f)
        cb.onLevel(7f)
        assertEquals(listOf(0.5f, 1f), host.levels)
    }

    @Test
    fun withoutLivePartialsNoTranscriptIsShown() {
        host.live = false
        listening()
        cb.onPartial("hello")
        assertEquals("", controller.ui.partial)
    }

    @Test
    fun aLongPartialKeepsItsEnd() {
        listening()
        cb.onPartial("a".repeat(1000) + "END")
        assertTrue(controller.ui.partial.endsWith("END"))
        assertTrue(controller.ui.partial.length <= 240)
    }

    // ---- problems ----

    @Test
    fun aMissingAddonIsAProblemWithAnInstallActionAndNothingIsStarted() {
        engine.availability = VoiceClient.Availability.NOT_INSTALLED
        controller.onMicTapped()
        assertEquals(DictationPhase.ERROR, phase)
        assertEquals(DictationProblem.ADDON_MISSING, controller.ui.problem)
        assertEquals(DictationAction.GET_ADDON, controller.ui.problem!!.action)
        assertEquals(0, engine.starts)
        assertTrue(timer.pending.isEmpty(), "this problem stays until the user acts")
    }

    @Test
    fun anAddonSignedWithAnotherKeyIsNotUsed() {
        engine.availability = VoiceClient.Availability.SIGNATURE_MISMATCH
        controller.onMicTapped()
        assertEquals(DictationProblem.ADDON_UNTRUSTED, controller.ui.problem)
        assertEquals(0, engine.starts)
    }

    @Test
    fun theMicrophonePermissionAndTheModelPointToTheAddonSetup() {
        controller.onMicTapped()
        cb.onError(VoiceError.MIC_PERMISSION, "open Kaon Voice once to allow the microphone")
        assertEquals(DictationProblem.MIC_PERMISSION, controller.ui.problem)
        assertEquals(DictationAction.OPEN_SETUP, controller.ui.problem!!.action)
        cb.onEnded(EndReason.ERROR)
        assertEquals(DictationProblem.MIC_PERMISSION, controller.ui.problem, "the end of the session does not hide the reason")

        controller.onMicTapped()
        cb.onError(VoiceError.NO_MODEL, null)
        assertEquals(DictationProblem.NO_MODEL, controller.ui.problem)
        assertEquals(DictationAction.OPEN_SETUP, controller.ui.problem!!.action)
    }

    @Test
    fun everyProtocolErrorMapsToAProblem() {
        for (e in VoiceError.entries) assertTrue(DictationController.problemFor(e) in DictationProblem.entries, "$e")
        assertEquals(DictationProblem.MIC_BLOCKED, DictationController.problemFor(VoiceError.MIC_SILENCED))
        assertEquals(DictationProblem.ADDON_UNTRUSTED, DictationController.problemFor(VoiceError.CALLER_REJECTED))
        assertEquals(DictationProblem.ADDON_VERSION, DictationController.problemFor(VoiceError.VERSION_MISMATCH))
    }

    @Test
    fun aTransientProblemClearsItselfAfterAFewSeconds() {
        listening()
        cb.onEnded(EndReason.NO_SPEECH)
        assertEquals(DictationProblem.NO_SPEECH, controller.ui.problem)
        assertEquals(1, timer.pending.size)
        assertEquals(DictationController.ERROR_SHOWN_MS, timer.pending.values.single())
        timer.fire()
        assertEquals(DictationUi.IDLE, controller.ui)
    }

    @Test
    fun aDeadServiceShowsAGenericProblem() {
        listening()
        cb.onError(VoiceError.SERVICE_DIED, null)
        cb.onEnded(EndReason.ERROR)
        assertEquals(DictationProblem.FAILED, controller.ui.problem)
    }

    @Test
    fun aClientThatRefusesToStartShowsAGenericProblem() {
        engine.acceptStart = false
        controller.onMicTapped()
        assertEquals(DictationPhase.ERROR, phase)
        assertEquals(DictationProblem.FAILED, controller.ui.problem)
    }

    @Test
    fun tappingTheMicAfterAProblemTriesAgain() {
        engine.availability = VoiceClient.Availability.NOT_INSTALLED
        controller.onMicTapped()
        engine.availability = VoiceClient.Availability.AVAILABLE
        controller.onMicTapped()
        assertEquals(DictationPhase.CONNECTING, phase)
        assertEquals(1, engine.starts)
        assertNull(controller.ui.problem)
    }

    @Test
    fun aPendingErrorTimerDoesNotHideANewDictation() {
        listening()
        cb.onEnded(EndReason.NO_SPEECH)
        controller.onMicTapped() // start again before the problem timed out
        assertTrue(timer.pending.isEmpty())
        assertEquals(DictationPhase.CONNECTING, phase)
    }

    // ---- gating and cancelling ----

    @Test
    fun nothingStartsWhereDictationIsNotAllowed() {
        // changed on purpose (voice fix): the tap used to go back to idle without a word, which looks like a dead key;
        // it now says so on the strip for a moment
        host.allowed = false
        controller.onMicTapped()
        assertEquals(DictationPhase.ERROR, phase)
        assertEquals(DictationProblem.NOT_HERE, controller.ui.problem)
        assertEquals(0, engine.starts)
        timer.fire()
        assertEquals(DictationPhase.IDLE, phase, "the message goes away by itself")
    }

    // ---- built in: setup first, never a silent tap ----

    @Test
    fun aMissingSetupStepIsShownAndOpensTheSetupScreenWithoutStarting() {
        for (p in listOf(DictationProblem.NEED_MODEL, DictationProblem.NEED_MIC)) {
            engine.setup = p
            controller.onMicTapped()
            assertEquals(DictationPhase.ERROR, phase)
            assertEquals(p, controller.ui.problem)
            assertEquals(DictationAction.KAON_SETUP, controller.ui.problem!!.action)
            assertEquals(p, host.setups.last(), "the setup screen opens on the tap")
            assertEquals(0, engine.starts, "nothing records before the setup is done")
            controller.cancel()
        }
    }

    @Test
    fun aSetupProblemWithoutAScreenIsOnlyShown() {
        // the previous dictation is still freeing the microphone and the model: said briefly, nothing opens, nothing starts
        engine.setup = DictationProblem.STILL_FINISHING
        controller.onMicTapped()
        assertEquals(DictationProblem.STILL_FINISHING, controller.ui.problem)
        assertTrue(host.setups.isEmpty())
        assertEquals(0, engine.starts)
    }

    @Test
    fun anEngineSwitchedOffAfterACrashOpensTheSetupWhichOffersTryAgain() {
        engine.setup = DictationProblem.ENGINE_OFF
        controller.onMicTapped()
        assertEquals(DictationProblem.ENGINE_OFF, controller.ui.problem)
        assertEquals(listOf(DictationProblem.ENGINE_OFF), host.setups)
        assertEquals(0, engine.starts)
    }

    @Test
    fun anEngineThatNeverAnswersIsGivenUpWithAMessage() {
        engine.timeoutMs = 8_000
        engine.noAnswer = DictationProblem.ADDON_NO_ANSWER
        controller.onMicTapped()
        assertEquals(DictationPhase.CONNECTING, phase)
        assertEquals(8_000L, timer.pending.values.single())
        val before = engine.releases
        timer.fire()
        assertEquals(DictationPhase.ERROR, phase)
        assertEquals(DictationProblem.ADDON_NO_ANSWER, controller.ui.problem)
        assertTrue(engine.releases > before, "the stuck binding is dropped")
        cb.onReady() // far too late
        assertEquals(DictationPhase.ERROR, phase)
    }

    @Test
    fun theNoAnswerTimerIsCancelledByReadyCancelAndRelease() {
        engine.timeoutMs = 5_000
        controller.onMicTapped()
        cb.onReady()
        assertTrue(timer.pending.isEmpty(), "ready: no timer left running")
        controller.cancel()
        controller.onMicTapped()
        assertEquals(1, timer.pending.size)
        controller.cancel()
        assertTrue(timer.pending.isEmpty(), "cancel: no timer left running")
        controller.onMicTapped()
        controller.release()
        assertTrue(timer.pending.isEmpty(), "release (keyboard closed): no timer left running")
    }

    @Test
    fun noTimerWithoutATimeout() {
        controller.onMicTapped()
        assertTrue(timer.pending.isEmpty())
    }

    @Test
    fun errorsAreWordedByTheEngine() {
        val words = object : DictationEngine by engine {
            override fun problemFor(error: VoiceError) = DictationProblem.MODEL_DAMAGED
        }
        val c = DictationController(words, host, timer)
        c.onMicTapped()
        cb.onError(VoiceError.MODEL_FAILED, null)
        assertEquals(DictationProblem.MODEL_DAMAGED, c.ui.problem)
    }

    @Test
    fun typingWhileTheMicrophoneIsOpenCancels() {
        listening()
        controller.onUserTyped()
        assertEquals(DictationPhase.IDLE, phase)
        cb.onFinal("ghost", "en", 0)
        assertTrue(host.inserted.isEmpty())
    }

    @Test
    fun typingWhileItWorksLetsTheTextArrive() {
        listening()
        controller.onMicTapped()
        controller.onUserTyped()
        assertEquals(DictationPhase.WORKING, phase)
        cb.onFinal("Still here.", "en", 0)
        assertEquals(1, host.inserted.size)
    }

    @Test
    fun typingDismissesAProblem() {
        engine.availability = VoiceClient.Availability.NOT_INSTALLED
        controller.onMicTapped()
        controller.onUserTyped()
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun cancelAlwaysFreesTheClientEvenWhenNothingSeemsToRun() {
        val before = engine.releases
        controller.cancel() // idle: a client still shutting down after its last event must be released too
        assertEquals(before + 1, engine.releases)
        controller.cancel()
        assertEquals(before + 2, engine.releases)
    }

    @Test
    fun aRepeatedFinalOfTheSameDictationIsInsertedOnlyOnce() {
        listening()
        cb.onFinal("Hello world.", "en", 0)
        cb.onFinal("Hello world.", "en", 1)
        cb.onFinal("Something else.", "en", 2)
        assertEquals(listOf<Pair<String, String?>>("Hello world." to "en"), host.inserted)
    }

    @Test
    fun aNewDictationInsertsItsOwnFinalAgain() {
        listening()
        cb.onFinal("One.", "en", 0)
        cb.onEnded(EndReason.DONE)
        listening()
        cb.onFinal("Two.", "en", 0)
        assertEquals(listOf<Pair<String, String?>>("One." to "en", "Two." to "en"), host.inserted)
    }

    @Test
    fun cancelIsSafeAtAnyTime() {
        controller.cancel()
        assertEquals(DictationPhase.IDLE, phase)
        listening()
        controller.cancel()
        assertEquals(DictationPhase.IDLE, phase)
        assertTrue(engine.releases > 0)
    }

    @Test
    fun anOldDictationCanNeverChangeANewOne() {
        listening()
        val old = cb
        controller.cancel()
        controller.onMicTapped()
        val phaseBefore = controller.ui
        old.onReady()
        old.onPartial("stale")
        old.onError(VoiceError.NO_MODEL, null)
        old.onEnded(EndReason.ERROR)
        assertEquals(phaseBefore, controller.ui)
    }

    @Test
    fun theFieldRefusingTheTextIsNotAnError() {
        host.insertResult = false
        listening()
        cb.onFinal("Hello.", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun releaseFreesTheClientAndGoesQuiet() {
        listening()
        controller.release()
        assertEquals(DictationPhase.IDLE, phase)
        assertTrue(timer.pending.isEmpty())
        cb.onFinal("late", "en", 0)
        assertTrue(host.inserted.isEmpty())
    }

    @Test
    fun anEndedSessionWithoutAFinalIsQuietlyIdle() {
        listening()
        cb.onEnded(EndReason.CANCELLED)
        assertEquals(DictationPhase.IDLE, phase)
        assertTrue(host.inserted.isEmpty())
    }

    // ---- the language ----

    @Test
    fun theLanguageComesFromTheLayoutLocaleUnlessDetectionIsOn() {
        assertEquals("en", dictationLanguage("en-US", auto = false))
        assertEquals("hi", dictationLanguage("hi-IN", auto = false))
        assertEquals("ar", dictationLanguage("ar", auto = false))
        assertEquals("tl", dictationLanguage("fil-PH", auto = false))
        assertEquals("no", dictationLanguage("nb-NO", auto = false))
        assertEquals("auto", dictationLanguage("en-US", auto = true))
        assertEquals("auto", dictationLanguage("", auto = false))
        assertEquals("auto", dictationLanguage("123", auto = false))
    }

    // ---- an interrupted dictation (the screen went off, the keyboard hid, the field was left) ----

    @Test
    fun anInterruptionWhileListeningStopsTheMicrophoneAndHandsTheWordsOnOutOfSight() {
        listening()
        cb.onPartial("hello wor")
        controller.interrupt()
        assertEquals(1, engine.stops, "the microphone stops at once, as on a tap")
        assertEquals(0, engine.releases - 1, "nothing is thrown away (one release came from the start)")
        assertEquals(DictationPhase.IDLE, phase, "nothing is shown any more")
        assertTrue(controller.finishingInBackground)
        cb.onPartial("hello world and")
        cb.onLevel(0.9f)
        assertEquals(DictationUi.IDLE, controller.ui, "its partials are not shown")
        assertTrue(host.levels.isEmpty())
        cb.onFinal("hello world", "en", 1)
        cb.onFinal("hello world", "en", 1)
        assertEquals(listOf<Pair<String, String?>>("hello world" to "en"), host.interrupted, "handed on once")
        assertTrue(host.inserted.isEmpty(), "never written as an ordinary dictation")
        cb.onEnded(EndReason.DONE)
        assertFalse(controller.finishingInBackground)
        assertEquals(DictationPhase.IDLE, phase)
        assertTrue(controller.backgroundMaxMs() !in timer.pending.values, "its time limit is gone with it")
    }

    @Test
    fun anInterruptionWhileWorkingLetsTheTextArriveOutOfSight() {
        listening()
        controller.onMicTapped()
        assertEquals(DictationPhase.WORKING, phase)
        controller.interrupt()
        assertEquals(1, engine.stops, "it was already stopped")
        assertEquals(DictationPhase.IDLE, phase)
        cb.onFinal("ok", null, 1)
        cb.onEnded(EndReason.DONE)
        assertEquals(listOf<Pair<String, String?>>("ok" to null), host.interrupted)
        assertTrue(host.inserted.isEmpty())
    }

    @Test
    fun anInterruptionWhileStartingOrShowingAProblemIsACancelAsBefore() {
        controller.onMicTapped()
        assertEquals(DictationPhase.CONNECTING, phase)
        val releases = engine.releases
        controller.interrupt()
        assertEquals(DictationPhase.IDLE, phase)
        assertEquals(releases + 1, engine.releases, "nothing was recorded yet: thrown away")
        assertFalse(controller.finishingInBackground)
        cb.onReady()
        cb.onFinal("late", null, 1)
        assertTrue(host.interrupted.isEmpty())
        assertTrue(host.inserted.isEmpty())

        controller.onMicTapped()
        cb.onError(VoiceError.MIC_FAILED, null)
        assertEquals(DictationPhase.ERROR, phase)
        controller.interrupt()
        assertEquals(DictationPhase.IDLE, phase)
    }

    @Test
    fun aProblemOutOfSightShowsNothingAndEndsIt() {
        listening()
        controller.interrupt()
        cb.onError(VoiceError.MIC_FAILED, null)
        assertEquals(DictationUi.IDLE, controller.ui, "the keyboard may be in another field by now")
        assertFalse(controller.finishingInBackground)
        cb.onEnded(EndReason.ERROR)
        assertEquals(DictationUi.IDLE, controller.ui)
    }

    @Test
    fun aTapWhileTheLastWordsAreStillBeingWrittenDoesNotThrowThemAway() {
        listening()
        controller.interrupt()
        val starts = engine.starts
        val releases = engine.releases
        controller.onMicTapped()
        assertEquals(DictationPhase.ERROR, phase)
        assertEquals(DictationProblem.STILL_FINISHING, controller.ui.problem)
        assertEquals(starts, engine.starts)
        assertEquals(releases, engine.releases, "the running one is not released")
        assertTrue(controller.finishingInBackground)
        controller.onUserTyped() // dismisses the message, not the dictation
        assertTrue(controller.finishingInBackground)
        controller.interrupt() // a second interruption leaves it alone too
        assertTrue(controller.finishingInBackground)
        cb.onFinal("still here", null, 1)
        cb.onEnded(EndReason.DONE)
        assertEquals(listOf<Pair<String, String?>>("still here" to null), host.interrupted)
        controller.onMicTapped()
        assertEquals(DictationPhase.CONNECTING, phase, "and once it is done a tap starts again")
    }

    @Test
    fun anInterruptedDictationThatNeverEndsIsGivenUp() {
        listening()
        controller.interrupt()
        assertEquals(controller.backgroundMaxMs(), timer.pending.values.single())
        assertTrue(controller.backgroundMaxMs() > DictationController.ENGINE_FINISH_MS, "never shorter than the engine's own limit")
        assertEquals(120_000L, DictationController.ENGINE_FINISH_MS)
        val releases = engine.releases
        timer.fire()
        assertFalse(controller.finishingInBackground)
        assertEquals(releases + 1, engine.releases)
        cb.onFinal("too late", null, 1)
        assertTrue(host.interrupted.isEmpty())
    }

    @Test
    fun cancelAndDropBackgroundEndItWithoutWords() {
        listening()
        controller.interrupt()
        controller.dropBackground()
        assertFalse(controller.finishingInBackground)
        cb.onFinal("gone", null, 1)
        assertTrue(host.interrupted.isEmpty())
        listening()
        controller.interrupt()
        controller.cancel()
        assertFalse(controller.finishingInBackground)
        cb.onFinal("gone too", null, 1)
        assertTrue(host.interrupted.isEmpty())
        assertTrue(timer.pending.isEmpty())
    }

    @Test
    fun theTimeLimitOutOfSightFollowsTheEnginesOwnLimit() {
        engine.finishMs = 200_000L
        listening()
        controller.interrupt()
        assertEquals(200_000L + DictationController.BACKGROUND_GRACE_MS, timer.pending.values.single())
        timer.fire()
        assertFalse(controller.finishingInBackground)
    }

    @Test
    fun theHostIsToldWhenTheDictationStartsAndStopsFinishingOutOfSight() {
        listening()
        assertEquals(0, host.backgroundChanges)
        controller.interrupt()
        assertEquals(1, host.backgroundChanges, "it starts finishing out of sight")
        cb.onFinal("x", null, 1)
        assertEquals(1, host.backgroundChanges)
        cb.onEnded(EndReason.DONE)
        assertEquals(2, host.backgroundChanges, "and it is done")
        cb.onEnded(EndReason.DONE)
        assertEquals(2, host.backgroundChanges, "once")
        listening()
        controller.interrupt()
        controller.dropBackground()
        assertEquals(4, host.backgroundChanges, "dropped")
        listening()
        controller.interrupt()
        controller.cancel()
        assertEquals(6, host.backgroundChanges, "cancelled")
        listening()
        controller.onMicTapped()
        cb.onFinal("plain", null, 1)
        cb.onEnded(EndReason.DONE)
        assertEquals(6, host.backgroundChanges, "never without an interruption")
    }

    @Test
    fun withoutAnInterruptionNothingChanges() {
        // the hosts that never call interrupt() (the setting off) get the controller of 0.1.32
        listening()
        controller.onMicTapped()
        cb.onFinal("plain", null, 1)
        cb.onEnded(EndReason.DONE)
        assertEquals(listOf<Pair<String, String?>>("plain" to null), host.inserted)
        assertTrue(host.interrupted.isEmpty())
        assertFalse(controller.finishingInBackground)
    }

    @Test
    fun aHostThatDoesNotHandleInterruptionsDropsTheWords() {
        val plain = object : DictationHost {
            val inserted = ArrayList<String>()
            override fun canDictate() = true
            override fun language() = "en"
            override fun livePartials() = true
            override fun insert(text: String, language: String?): Boolean { inserted += text; return true }
            override fun onChanged(ui: DictationUi) {}
            override fun onLevel(level: Float) {}
        }
        assertFalse(plain.insertInterrupted("x", null))
    }

    // ---- "Show words as I speak": the words heard so far in the field ----

    @Test
    fun offTheWordsStayOnTheStripAndTheEngineIsNotAskedForLivePreviewsAsIn0136() {
        host.inField = false
        listening()
        assertFalse(engine.options!!.live)
        cb.onPartial("hello wor")
        assertEquals("hello wor", controller.ui.partial)
        cb.onFinal("Hello world.", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertTrue(host.previews.isEmpty(), "nothing is shown in the field: ${host.previews}")
        assertEquals(listOf<Pair<String, String?>>("Hello world." to "en"), host.inserted)
    }

    @Test
    fun onTheWordsGoIntoTheFieldAndTheFinalReplacesThem() {
        host.inField = true
        listening()
        assertTrue(engine.options!!.live, "the engine makes previews from new speech")
        cb.onPartial("hello wor")
        cb.onPartial("hello world")
        assertEquals(listOf("hello wor", "hello world"), host.previews)
        assertEquals("", controller.ui.partial, "not on the strip as well")
        cb.onFinal("Hello world.", "en", 0)
        cb.onEnded(EndReason.DONE)
        assertEquals(listOf<Pair<String, String?>>("Hello world." to "en"), host.inserted)
        assertEquals(listOf("hello wor", "hello world"), host.previews, "the insert replaces them; nothing else is taken out")
    }

    @Test
    fun withoutLiveTextNothingIsShownAnywhere() {
        host.live = false
        host.inField = true
        listening()
        assertFalse(engine.options!!.live)
        assertFalse(engine.options!!.partials)
    }

    @Test
    fun theWordsShownAreTakenOutWhenTheDictationEndsWithoutText() {
        host.inField = true
        listening()
        cb.onPartial("um")
        cb.onFinal("", "en", 0)
        assertEquals(listOf("um", ""), host.previews)
        cb.onEnded(EndReason.NO_SPEECH)
        assertEquals(listOf("um", ""), host.previews, "taken out once")
    }

    @Test
    fun theWordsShownAreTakenOutOnCancelOnAnErrorAndWhenTheUserTypes() {
        host.inField = true
        listening()
        cb.onPartial("one")
        controller.release()
        assertEquals(listOf("one", ""), host.previews)

        host.previews.clear()
        listening()
        cb.onPartial("two")
        cb.onError(VoiceError.MODEL_FAILED, null)
        assertEquals(listOf("two", ""), host.previews)
        controller.release()

        host.previews.clear()
        listening()
        cb.onPartial("three")
        controller.onUserTyped()
        assertEquals(listOf("three", ""), host.previews, "the key goes where the words were, never into them")
        assertTrue(host.inserted.isEmpty())
    }

    @Test
    fun aStyleThatDropsTheFinalAlsoDropsAPreviewOfIt() {
        host.inField = true
        val style = ShoutingStyle()
        host.style = style
        listening()
        cb.onPartial("drop")
        cb.onPartial("kal")
        assertEquals(listOf("KAL"), host.previews, "a preview is styled like the final, so the echo of a prompt never shows")
    }
}
