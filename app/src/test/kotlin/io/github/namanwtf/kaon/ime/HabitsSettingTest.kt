package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Leave chat shorthand as you type it" and "Learn from your corrections" through the real typing logic and prediction, on a
 * fixed script of chat shorthand, missing apostrophes, recurring typos and fixes by hand, typed keystroke by keystroke with
 * seeded noisy taps ([HabitsReplay]): with both off, every text and every bar is exactly what Kaon 0.1.10 gave
 * (`habits/settings_golden_0110.txt`, written by the same replay on 0.1.10 itself, 68291c2).
 */
class HabitsSettingTest {
    private val golden: List<String> =
        File("src/test/resources/habits/settings_golden_0110.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    private fun off(logic: InputLogic) {
        logic.config.chatShorthand = false
        logic.config.learnCorrections = false
    }

    private fun on(logic: InputLogic) {
        logic.config.chatShorthand = true
        logic.config.learnCorrections = true
    }

    @Test
    fun withBothSettingsOffEveryTextAndEveryBarIsExactlyThoseOf0110() {
        val got = HabitsReplay.run(configure = ::off).lines()
        assertEquals(golden.size, got.size, "one line per line of the script")
        for (i in golden.indices) {
            assertEquals(golden[i], got[i], "line ${i + 1} of the script (${HabitsReplay.SCRIPT[i]}) differs from 0.1.10 with both settings off")
        }
    }

    @Test
    fun theSettingsAreOnByDefaultAndTheirKeysAreTheOnesTheServiceReads() {
        assertTrue(KaonPrefs.Defaults.CHAT_SHORTHAND)
        assertTrue(KaonPrefs.Defaults.LEARN_CORRECTIONS)
        assertEquals("chat_shorthand", KaonPrefs.Keys.CHAT_SHORTHAND)
        assertEquals("learn_corrections", KaonPrefs.Keys.LEARN_CORRECTIONS)
    }

    @Test
    fun withBothOnTheShorthandStaysAndTheRecurringTyposAreFixedOnceLearned() {
        val r = HabitsReplay.run(configure = ::on)
        File(System.getProperty("java.io.tmpdir"), "kaon-habits-on.txt").writeText(r.lines().joinToString("\n"))
        val texts = r.texts
        val script = HabitsReplay.SCRIPT
        fun textOf(line: String) = texts[script.indexOf(line)]
        assertTrue(textOf("idk tbh, ofc i will do it").contains("ofc"), "ofc is left as typed: ${textOf("idk tbh, ofc i will do it")}")
        assertTrue(!textOf("idk tbh, ofc i will do it").contains("off"), "ofc is not turned into off")
        assertEquals("going to sleep", textOf("gng{1} to sleep"), "the full form is offered first on the bar")
    }
}
