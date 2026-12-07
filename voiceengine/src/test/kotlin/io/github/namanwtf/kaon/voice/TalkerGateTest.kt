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

    @Test fun soundWellUnderTheUsersLevelCountsOnlyAsWithoutTheGain() {
        val g = TalkerGate()
        utterance(g, 0.004f, 0.005f, 0.006f)
        val level = g.level
        assertEquals(0.005f, level, "the median of the last three")
        // under a quarter of the level (12 dB) the detector heard the frame without the gain (TalkerGate.prepare): its
        // verdict passes unchanged, inside an utterance and while waiting, and the gate adds nothing to it
        assertEquals(0.1f, g.filter(0.1f, level * 0.24f, 8f, 0f, inSpeech = true))
        assertEquals(0.9f, g.filter(0.9f, level * 0.24f, 8f, 0f, inSpeech = true), "what the detector heard unaided stays heard")
        assertEquals(0.9f, g.filter(0.9f, level * 0.26f, 8f, 0f, inSpeech = true))
        repeat(40) { assertEquals(0.1f, g.filter(0.1f, level * 0.2f, 8f, 0f, inSpeech = false)) }
        // a quiet syllable under the gate (someone else) does not start an utterance on the gate's word, nor move the level
        repeat(5) { g.filter(0.1f, level * 0.2f, 8f, 0f, inSpeech = false) }
        g.filter(0.1f, level * 0.05f, 8f, level * 0.2f, inSpeech = false)
        assertFalse(g.takeStart())
        assertEquals(level, g.level)
        // and the frames [prepare] marked as heard without the gain pass unchanged whatever their level
        assertEquals(0.7f, g.filter(0.7f, level, 8f, 0f, inSpeech = false, unboosted = true))
    }

    @Test fun aFrameHeldBackCountsAtLeastAsMuchAsTheQuieterOneTheDetectorHeardUnaided() {
        // a user right at the edge of the range: the quieter frames of a syllable reach the detector without the gain, its
        // loudest is lifted and held back while waiting. Held, it still counts as much as the unaided frame before it, so
        // the endpointer sees the run of speech the switch off would have seen
        val g = TalkerGate()
        utterance(g, 0.047f, 0.047f, 0.047f)
        assertEquals(0.52f, g.filter(0.52f, 0.0104f, 1.7f, 0f, inSpeech = false, unboosted = true))
        assertEquals(0.52f, g.filter(0.8f, 0.0119f, 1.7f, 0f, inSpeech = false, unboosted = false), "held, but not below 0.52")
        assertEquals(0.55f, g.filter(0.55f, 0.0110f, 1.7f, 0f, inSpeech = false, unboosted = true))
        // a held frame quieter than that unaided one says nothing beyond the gate's own rule
        g.filter(0.6f, 0.0110f, 1.7f, 0f, inSpeech = false, unboosted = true)
        assertEquals(0f, g.filter(0.9f, 0.0105f, 1.7f, 0f, inSpeech = false, unboosted = false))
        // and with no frame heard unaided yet, a held frame stays held
        val h = TalkerGate()
        assertEquals(0f, h.filter(0.9f, 0.004f, 8f, 0f, inSpeech = false))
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
        // before the dictation's first utterance a longer pause still reaches back to the first word (up to MAX_BACK)...
        val k = TalkerGate()
        k.filter(0.2f, 0.001f, 2f, 0.004f, inSpeech = false, syllableOnset = 7)
        repeat(TalkerGate.CHAIN_FRAMES + 5) { k.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
        repeat(6) { k.filter(0.9f, 0.004f, 16f, 0f, inSpeech = false) }
        k.filter(0.6f, 0.001f, 16f, 0.004f, inSpeech = false, syllableOnset = 6)
        assertTrue(k.takeStart())
        assertEquals(minOf(7 + TalkerGate.CHAIN_FRAMES + 5 + 6 + 1, TalkerGate.MAX_BACK), k.startBack)
        // ...and after it, syllables further apart than CHAIN_FRAMES are separate phrases
        repeat(5) { k.filter(0.9f, 0.004f, 16f, 0.004f, inSpeech = true) }
        k.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) // the utterance ends
        k.filter(0.2f, 0.001f, 16f, 0.004f, inSpeech = false, syllableOnset = 7)
        repeat(TalkerGate.CHAIN_FRAMES + 5) { k.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
        repeat(6) { k.filter(0.9f, 0.004f, 16f, 0f, inSpeech = false) }
        k.filter(0.6f, 0.001f, 16f, 0.004f, inSpeech = false, syllableOnset = 6)
        assertTrue(k.takeStart())
        assertEquals(6, k.startBack)
    }

    @Test fun tapsAndKnocksCountForNothing() {
        val g = TalkerGate()
        // a short syllable (onset to dip under SHORT_FRAMES) neither starts an utterance...
        repeat(3) { g.filter(0.9f, 0.006f, 16f, 0f, inSpeech = false) }
        g.filter(0.6f, 0.001f, 16f, 0.006f, inSpeech = false, syllableOnset = 1)
        repeat(5) { g.filter(0.9f, 0.006f, 16f, 0f, inSpeech = false) }
        assertFalse(g.takeStart())
        // ...nor teaches the level
        repeat(3) { g.filter(0.9f, 0.004f, 16f, 0.004f, inSpeech = true) }
        repeat(5) { g.filter(0.9f, 0.04f, 16f, 0.04f, inSpeech = true, syllableOnset = 2) }
        g.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false)
        assertEquals(0.004f, g.level)
    }

    @Test fun clearSyllablesUnderTheRangeBringTheLevelBackDown() {
        val g = TalkerGate()
        utterance(g, 0.04f, 0.04f, 0.04f) // the user close, or three knocks the gain lifted
        assertEquals(0.04f, g.level)
        // three clear syllables 18 dB under, within 2 s, following on from the user: the user further away (the detector
        // hears them without the gain, and with the switch off would not have called them speech)
        repeat(3) {
            repeat(4) { assertEquals(0.1f, g.filter(0.1f, 0.005f, 16f, 0f, inSpeech = false)) }
            g.filter(0.1f, 0.002f, 16f, 0.005f, inSpeech = false, syllableOnset = 4, clarity = 20f)
            repeat(4) { g.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
        }
        assertEquals(0.005f, g.level)
        // and the user's next syllable starts an utterance that reaches back to the first of the three
        repeat(3) { g.filter(0.9f, 0.005f, 16f, 0f, inSpeech = false) }
        assertTrue(g.takeStart())
        assertEquals(4 + 4 + 4 + 1 + 4 + 4 + 1 + 4 + 3, g.startBack)
        // a murmur under the range (several voices further away) does not stand out of its own background: no way down
        val h = TalkerGate()
        utterance(h, 0.04f, 0.04f, 0.04f)
        repeat(10) {
            repeat(4) { h.filter(0.9f, 0.005f, 16f, 0f, inSpeech = false) }
            h.filter(0.3f, 0.002f, 16f, 0.005f, inSpeech = false, syllableOnset = 4, clarity = 5f)
            repeat(4) { h.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
        }
        assertEquals(0.04f, h.level)
        // nor does a voice that starts after a pause of more than 1.28 s from the user's last syllable: someone else
        for ((pause, followed) in listOf(20 to true, 36 to true, 45 to false, 60 to false)) {
            val m = TalkerGate()
            utterance(m, 0.04f, 0.04f, 0.04f)
            repeat(pause) { m.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
            repeat(6) {
                repeat(4) { m.filter(0.9f, 0.005f, 16f, 0f, inSpeech = false) }
                m.filter(0.3f, 0.002f, 16f, 0.005f, inSpeech = false, syllableOnset = 4, clarity = 20f)
                repeat(4) { m.filter(0.1f, 0.0003f, 16f, 0f, inSpeech = false) }
            }
            assertEquals(if (followed) 0.005f else 0.04f, m.level, "after a pause of $pause frames")
            assertFalse(!followed && m.takeStart(), "after a pause of $pause frames")
        }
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
