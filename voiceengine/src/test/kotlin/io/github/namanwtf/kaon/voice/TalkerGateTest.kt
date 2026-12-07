package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.audio.TalkerGate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The gate after the voice detector that keeps what the gain lifted from starting or holding open an utterance not the user's. */
class TalkerGateTest {

    @Test fun framesTheGainLeftAloneReachTheEndpointerUnchanged() {
        val g = TalkerGate()
        // even well under a known level, and with no syllable: a frame at gain 1 is judged as without the gain
        g.filter(0.9f, 0.01f, 4f, 0.01f, inSpeech = true)
        g.filter(0.1f, 0.0001f, 4f, 0f, inSpeech = false) // the utterance ends: the level is 0.01
        assertEquals(0.01f, g.level)
        for (p in floatArrayOf(0f, 0.4f, 0.9f)) {
            assertEquals(p, g.filter(p, 0.0001f, 1f, 0f, inSpeech = false))
            assertEquals(p, g.filter(p, 0.0001f, 1f, 0f, inSpeech = true))
        }
        assertFalse(g.takeStart())
    }

    @Test fun aLiftedSoundWithoutASyllableNeverStartsAnUtterance() {
        val g = TalkerGate()
        // a fan that switched on: speech to the detector once lifted, but it never falls again, so no syllable is confirmed
        repeat(200) {
            assertEquals(0f, g.filter(0.95f, 0.003f, 8f, 0f, inSpeech = false))
            assertFalse(g.takeStart())
        }
    }

    @Test fun aLiftedSyllableStartsTheUtteranceWhereItFallsAgain() {
        val g = TalkerGate()
        repeat(5) { assertEquals(0f, g.filter(0.9f, 0.004f, 8f, 0f, inSpeech = false)) } // held back
        assertFalse(g.takeStart())
        g.filter(0.4f, 0.001f, 8f, 0.004f, inSpeech = false) // its dip: the syllable is confirmed
        assertTrue(g.takeStart())
        assertFalse(g.takeStart(), "once")
    }

    @Test fun aDetectorThatCallsTheSyllableSpeechLateStillStartsOnIt() {
        // Silero can follow a quiet syllable a few frames late: its speech frames come around and after the dip
        val g = TalkerGate()
        g.filter(0.3f, 0.004f, 8f, 0f, inSpeech = false)
        g.filter(0.6f, 0.002f, 8f, 0f, inSpeech = false)
        g.filter(0.4f, 0.001f, 8f, 0.004f, inSpeech = false) // the dip
        assertFalse(g.takeStart())
        g.filter(0.8f, 0.0008f, 8f, 0f, inSpeech = false)
        assertFalse(g.takeStart())
        assertEquals(0.9f, g.filter(0.9f, 0.003f, 8f, 0f, inSpeech = false))
        assertTrue(g.takeStart())
    }

    @Test fun aSyllableWithTooFewSpeechFramesDoesNotStart() {
        val g = TalkerGate()
        repeat(2) { g.filter(0.9f, 0.004f, 8f, 0f, inSpeech = false) }
        g.filter(0.2f, 0.001f, 8f, 0.004f, inSpeech = false)
        repeat(20) { g.filter(0.2f, 0.0002f, 8f, 0f, inSpeech = false) }
        assertFalse(g.takeStart())
    }

    /** An utterance of the user's syllables at [level], ended. */
    private fun utterance(g: TalkerGate, vararg peaks: Float) {
        for (p in peaks) {
            g.filter(0.9f, p, 8f, 0f, inSpeech = true)
            g.filter(0.9f, p / 3, 8f, p, inSpeech = true)
        }
        g.filter(0.1f, 0.0002f, 8f, 0f, inSpeech = false)
    }

    @Test fun soundWellUnderTheUsersLevelNeitherKeepsAnUtteranceOpenNorStartsOne() {
        val g = TalkerGate()
        utterance(g, 0.004f, 0.005f, 0.006f)
        val level = g.level
        assertTrue(level in 0.0055f..0.0065f, "level $level")
        // inside the next utterance and while waiting: under a quarter of the level (12 dB) is not speech
        assertEquals(0f, g.filter(0.9f, level * 0.24f, 8f, 0f, inSpeech = true))
        assertEquals(0.9f, g.filter(0.9f, level * 0.26f, 8f, 0f, inSpeech = true))
        repeat(40) { assertEquals(0f, g.filter(0.9f, level * 0.2f, 8f, 0f, inSpeech = false)) }
        // a quiet syllable under the gate (someone else) neither starts an utterance nor moves the level
        repeat(5) { g.filter(0.9f, level * 0.2f, 8f, 0f, inSpeech = false) }
        g.filter(0.9f, level * 0.05f, 8f, level * 0.2f, inSpeech = false)
        assertFalse(g.takeStart())
        assertEquals(level, g.level)
    }

    @Test fun theLevelNeverFallsDuringAnUtteranceAndFollowsTheUserBetweenThem() {
        val g = TalkerGate()
        utterance(g, 0.008f, 0.008f)
        assertEquals(0.008f, g.level)
        // a quieter user (9 dB down) in the next utterance: heard, the level holds during it and follows once it ends
        g.filter(0.9f, 0.003f, 8f, 0f, inSpeech = true)
        g.filter(0.9f, 0.001f, 8f, 0.0028f, inSpeech = true)
        assertEquals(0.008f, g.reference)
        g.filter(0.1f, 0.0002f, 8f, 0f, inSpeech = false)
        assertEquals(0.0028f, g.level)
    }

    @Test fun oneLoudSyllableMovesTheLevelByAtMost3dB() {
        val g = TalkerGate()
        utterance(g, 0.004f, 0.04f) // a cough ten times louder than the user
        assertTrue(g.level <= 0.004f * TalkerGate.STEP * 1.0001f, "level ${g.level}")
    }

    @Test fun resetForgetsTheUser() {
        val g = TalkerGate()
        utterance(g, 0.004f)
        g.reset()
        assertEquals(0f, g.level)
        assertEquals(0f, g.reference)
    }
}
