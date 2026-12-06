package io.github.namanwtf.kaon.e2e

import android.text.InputType
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.kaon.stats.Counter
import io.github.namanwtf.kaon.stats.TypingStats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The typing stats count real key presses on the real keyboard (the settings and the keyboard share one process, so the
 * totals are read straight from the object both use), and count nothing in a field that asks for no suggestions or with the switch off.
 */
@RunWith(AndroidJUnit4::class)
class StatsTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule()

    private val stats get() = TypingStats.get(context)

    @Before
    fun clean() {
        stats.enabled = true
        stats.reset()
    }

    @After
    fun restore() {
        stats.enabled = true
        stats.reset()
    }

    @Test
    fun wordsTypedInAnOrdinaryFieldAreCounted() {
        val keyboard = openEditor()
        keyboard.type("hello world ")
        keyboard.assertText("hello world ")
        val s = stats.snapshot()
        assertEquals(2, s[Counter.WORDS_TAPPED])
        assertEquals(2, s.wordsTyped)
        assertEquals(0, s[Counter.TAPS_SAVED])
    }

    @Test
    fun nothingIsCountedInAFieldThatAsksForNoSuggestions() {
        // (a password field has a different key layout than the robot taps; the unit tests cover it)
        val keyboard = openEditor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        keyboard.type("secret words ")
        keyboard.assertText("secret words ")
        assertTrue(stats.snapshot().isEmpty)
    }

    @Test
    fun nothingIsCountedWithTheSwitchOff() {
        stats.enabled = false
        val keyboard = openEditor()
        keyboard.type("hello world ")
        keyboard.assertText("hello world ")
        assertTrue(stats.snapshot().isEmpty)
    }

    @Test
    fun theTotalsAreWrittenWhenTheKeyboardIsDone() {
        val keyboard = openEditor()
        keyboard.type("hello ")
        keyboard.assertText("hello ")
        stats.flush()
        val stored = context.getSharedPreferences("kaon_stats", android.content.Context.MODE_PRIVATE)
        assertEquals(1L, stored.getLong("n_words_tapped", 0L))
    }
}
