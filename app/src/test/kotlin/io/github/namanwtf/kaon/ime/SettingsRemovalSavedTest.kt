package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.vault.FakeSealer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A word or a personal detail removed in Settings is written to the disk at once, in the background: not 30 seconds later,
 * when the settings may be gone and the process with them.
 */
class SettingsRemovalSavedTest {
    private val dir = PredictionTestSupport.tempDir()
    private val sealer = FakeSealer()
    private val wordsScheduler = ManualScheduler()
    private val personalScheduler = ManualScheduler()
    private val words = UserDictionaryStore(dir, wordsScheduler, 30_000L, sealer = sealer)
    private val personal = PersonalDetailsStore(dir, sealer, personalScheduler, 30_000L) { 20_000L }
    private val actions = KaonLearnedDataActions(words, personal)

    @Test
    fun aWordRemovedInSettingsIsWrittenAtOnce() {
        words.dictionary("en").learnPick("zorblax", false)
        words.changed("en")
        words.saveNow()
        assertTrue(actions.forgetWord("en", "zorblax"))
        wordsScheduler.runQueued() // the background thread runs; nothing that waits for the delay
        assertEquals(emptyList(), UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = sealer).dictionary("en").learnedWords())
    }

    @Test
    fun aPersonalDetailRemovedInSettingsIsWrittenAtOnce() {
        personal.loaded()
        repeat(2) { personal.observe(PersonalKind.EMAIL, "naman@example.com") }
        personal.saveNow()
        assertTrue(actions.forgetPersonal(PersonalKind.EMAIL, "naman@example.com"))
        personalScheduler.runQueued()
        val again = PersonalDetailsStore(dir, sealer, ManualScheduler(), 30_000L) { 20_000L }
        assertEquals(emptyList(), again.all().map { it.value })
    }
}
