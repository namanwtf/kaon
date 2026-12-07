package io.github.namanwtf.kaon.ime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The numbers of [LearnedNamesReplay]: how well the keyboard learns the names and places one person types, with "Learn names
 * and places" off (0.1.8) and on. The assertions hold what the setting claims; nothing it does not change may get worse.
 */
class LearnedNamesReplayTest {
    @Test
    fun learnNamesAndPlaces() {
        val before = LearnedNamesReplay.run(PredictionTestSupport.provider(), learnNames = false)
        val after = LearnedNamesReplay.run(PredictionTestSupport.provider(), learnNames = true)
        println("== learned names, off (0.1.8): $before")
        println("== learned names, on:          $after")
        assertTrue(after.nameNextHit > before.nameNextHit * 3, "names after the words names follow: ${before.nameNextHit} -> ${after.nameNextHit}")
        assertTrue(after.afterNameWordHit > before.afterNameWordHit, "the next word after those words: ${before.afterNameWordHit} -> ${after.afterNameWordHit}")
        assertTrue(after.allNextHit >= before.allNextHit, "the next word anywhere: ${before.allNextHit} -> ${after.allNextHit}")
        assertTrue(after.lowerWordsRight > before.lowerWordsRight, "chat words in lower case: ${before.lowerWordsRight} -> ${after.lowerWordsRight}")
        assertTrue(after.completionHit >= before.completionHit, "completion with capital")
        assertTrue(after.slipFixed >= before.slipFixed, "slips to a name")
        assertEquals(0, after.keptWrong, "a learned name is never auto-corrected away")
        assertTrue(after.phraseHit >= before.phraseHit, "phrases")
    }
}
