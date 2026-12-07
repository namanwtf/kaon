package io.github.namanwtf.kaon.dictation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.swipe.LastExit
import io.github.namanwtf.kaon.ime.swipe.NeuralGuards
import io.github.namanwtf.kaon.ime.swipe.NeuralStatus
import io.github.namanwtf.kaon.ime.swipe.PersistentNeuralGuard
import io.github.namanwtf.kaon.ime.swipe.PrefsGuardState
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The built-in voice typing's crash sentinel is one guard per process: the keyboard's engine, Settings and the setup screen
 * share it, so reading the verdict while the keyboard's first dictation runs can never switch voice typing off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VoiceEngineGuardTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw get() = context.getSharedPreferences(VoiceEngineGuard.FILE, Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        raw.edit().clear().commit()
        VoiceEngineGuard.install(null)
    }

    @After
    fun tearDown() = VoiceEngineGuard.install(null)

    /** A new process: the guard is built again from the stored state. */
    private fun newProcess(exit: LastExit = LastExit.UNKNOWN) {
        VoiceEngineGuard.install(
            PersistentNeuralGuard(PrefsGuardState(raw), cpuHasSme = { false }, stamp = NeuralGuards.stampOf(context), lastExit = { exit }),
        )
    }

    @Test
    fun theKeyboardSettingsAndTheSetupScreenShareOneGuard() {
        assertSame(VoiceEngineGuard.get(context), VoiceEngineGuard.get(context.applicationContext))
    }

    @Test
    fun settingsReadingTheVerdictDuringTheFirstDictationNeverSwitchesVoiceOff() {
        // the keyboard's engine starts its first dictation: the sentinel is written before the model loads
        val keyboard = VoiceEngineGuard.get(context)
        assertTrue(keyboard.mayUseNeural())
        keyboard.beginFirstUse()
        // meanwhile Settings resumes, gets focus, and the setup screen reads its state: all in this same process
        repeat(3) { assertFalse(VoiceEngineGuard.isOff(context), "a running dictation is not a crash") }
        keyboard.endFirstUse(ran = true)
        assertFalse(VoiceEngineGuard.isOff(context))
        assertTrue(keyboard.proven)
        assertEquals(NeuralStatus.AVAILABLE, keyboard.status())
        // and the next process starts clean
        newProcess()
        assertFalse(VoiceEngineGuard.isOff(context))
        assertEquals(NeuralStatus.AVAILABLE, VoiceEngineGuard.get(context).status())
    }

    @Test
    fun isOffOnlyReadsTheStoredVerdictAndNeverTheSentinel() {
        VoiceEngineGuard.get(context).beginFirstUse()
        // the process dies during the dictation; in the next one Settings is opened first
        newProcess()
        assertFalse(VoiceEngineGuard.isOff(context), "the screens do not decide")
        assertTrue(raw.getBoolean("attempting", false), "the sentinel is left for the keyboard to judge")
        // the keyboard's next field reads it: a crash switches voice typing off, and the screens say so from then on
        assertEquals(NeuralStatus.DISABLED_AFTER_CRASH, VoiceEngineGuard.get(context).status())
        assertTrue(VoiceEngineGuard.isOff(context))
    }

    @Test
    fun tryAgainClearsTheVerdictOfTheSharedGuard() {
        VoiceEngineGuard.get(context).beginFirstUse()
        newProcess()
        val keyboard = VoiceEngineGuard.get(context)
        assertFalse(keyboard.mayUseNeural())
        VoiceEngineGuard.reset(context)
        assertFalse(VoiceEngineGuard.isOff(context))
        assertTrue(keyboard.mayUseNeural(), "the keyboard's own guard sees it at once")
        assertFalse(keyboard.proven, "the next dictation is a guarded first use again")
    }

    @Test
    fun aLowMemoryKillDuringTheFirstDictationDoesNotSwitchVoiceOff() {
        VoiceEngineGuard.get(context).beginFirstUse()
        newProcess(LastExit.NOT_A_CRASH)
        assertEquals(NeuralStatus.AVAILABLE, VoiceEngineGuard.get(context).status())
        assertFalse(VoiceEngineGuard.isOff(context))
        assertFalse(raw.getBoolean("attempting", false))
    }

    @Test
    fun voiceIsSwitchedOffAfterThreeLowMemoryKillsInARowAndTryAgainBringsItBack() {
        // a low-RAM phone: the speech model loads, the process is killed for memory, and this would repeat for ever
        repeat(3) { n ->
            val g = VoiceEngineGuard.get(context)
            assertTrue(g.mayUseNeural(), "before kill ${n + 1}")
            g.beginFirstUse()
            newProcess(LastExit.NOT_A_CRASH)
        }
        assertEquals(NeuralStatus.DISABLED_AFTER_CRASH, VoiceEngineGuard.get(context).status())
        assertTrue(VoiceEngineGuard.isOff(context), "the screens show \"stopped working\" with Try again")
        VoiceEngineGuard.reset(context)
        assertFalse(VoiceEngineGuard.isOff(context))
        assertTrue(VoiceEngineGuard.get(context).mayUseNeural())
    }
}
