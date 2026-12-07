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
        repeat(2) { g.filter(0.9f, 0.01f, 4f, 0.01f, inSpeech = true) } // two syllables: a level is never learned from one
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
        assertEquals(0.005f, level, "the median of the last three")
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
        repeat(2) {
            g.filter(0.9f, 0.003f, 8f, 0f, inSpeech = true)
            g.filter(0.9f, 0.001f, 8f, 0.0028f, inSpeech = true)
        }
        assertEquals(0.008f, g.reference)
        g.filter(0.1f, 0.0002f, 8f, 0f, inSpeech = false)
        assertEquals(0.0028f, g.level)
    }

    @Test fun oneLoudSyllableDoesNotMoveTheLevel() {
        val g = TalkerGate()
        utterance(g, 0.004f, 0.04f, 0.004f, 0.004f) // a cough ten times louder than the user
        assertEquals(0.004f, g.level)
        // nor as the first syllable inside the first utterance, right after the one that started it
        val h = TalkerGate()
        utterance(h, 0.004f, 0.04f)
        assertEquals(0.004f, h.level)
    }

    @Test fun louderSyllablesRaiseTheLevelByAtMost3dBEach() {
        val g = TalkerGate()
        utterance(g, 0.004f, 0.004f, 0.04f, 0.04f, 0.04f)
        assertTrue(g.level <= 0.004f * TalkerGate.STEP * TalkerGate.STEP * 1.0001f, "level ${g.level}")
    }

    @Test fun aSoundTheGainDidNotLiftSaysNothingAboutTheUser() {
        // the review's lock-out: a cough loud enough on its own (gain 1) at the start of a dictation, then a quiet user
        val g = TalkerGate()
        g.filter(0.9f, 0.15f, 1f, 0f, inSpeech = true)
        g.filter(0.9f, 0.05f, 1f, 0.15f, inSpeech = true)
        g.filter(0.1f, 0.0002f, 1f, 0f, inSpeech = false)
        assertEquals(0f, g.level)
        assertEquals(0f, g.reference)
        // the user's lifted syllables then start an utterance and keep it open
        repeat(3) { g.filter(0.9f, 0.004f, 8f, 0f, inSpeech = false) }
        g.filter(0.4f, 0.001f, 8f, 0.004f, inSpeech = false, syllableOnset = 5)
        assertTrue(g.takeStart())
        assertEquals(0.9f, g.filter(0.9f, 0.004f, 8f, 0f, inSpeech = true))
    }

    @Test fun aStartReachesBackToThePhrasesFirstSyllable() {
        // a quiet first word the detector did not hear (the gain was still rising), a pause, then the next word: the start comes
        // on the second word, and startBack reaches back to the first word's onset
        val g = TalkerGate()
        g.filter(0.2f, 0.001f, 2f, 0.004f, inSpeech = false, syllableOnset = 7) // the first word's dip, 7 frames after its onset
        repeat(15) { g.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) } // a 0.5 s pause
        repeat(3) { g.filter(0.9f, 0.004f, 16f, 0f, inSpeech = false) }
        assertTrue(g.takeStart(), "within START_WINDOW of the first word's dip")
        assertEquals(7 + 15 + 3, g.startBack) // from the first word's onset: its 7 frames, the pause, the three held frames
        // a longer pause: the start waits for the second word's dip, and still reaches back to the first
        val h = TalkerGate()
        h.filter(0.2f, 0.001f, 2f, 0.004f, inSpeech = false, syllableOnset = 7)
        repeat(22) { h.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) } // 0.7 s
        repeat(6) { h.filter(0.9f, 0.004f, 16f, 0f, inSpeech = false) }
        assertFalse(h.takeStart())
        h.filter(0.6f, 0.001f, 16f, 0.004f, inSpeech = false, syllableOnset = 6)
        assertTrue(h.takeStart())
        assertEquals(7 + 22 + 6 + 1, h.startBack)
        // syllables further apart than CHAIN_FRAMES are separate phrases
        val k = TalkerGate()
        k.filter(0.2f, 0.001f, 2f, 0.004f, inSpeech = false, syllableOnset = 7)
        repeat(TalkerGate.CHAIN_FRAMES + 5) { k.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
        repeat(6) { k.filter(0.9f, 0.004f, 16f, 0f, inSpeech = false) }
        k.filter(0.6f, 0.001f, 16f, 0.004f, inSpeech = false, syllableOnset = 6)
        assertTrue(k.takeStart())
        assertEquals(6, k.startBack)
    }

    @Test fun resetForgetsTheUser() {
        val g = TalkerGate()
        utterance(g, 0.004f)
        g.reset()
        assertEquals(0f, g.level)
        assertEquals(0f, g.reference)
        assertEquals(0, g.startBack)
    }
}
