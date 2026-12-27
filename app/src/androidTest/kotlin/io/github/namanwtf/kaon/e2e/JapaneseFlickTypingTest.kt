package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.kaon.ime.cjk.Cjk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Japanese on the 12 kana keys on the real keyboard (docs/CJK.md, "Japanese"): a tap types the kana on the key, a flick the
 * kana on that side, and the ゛ key changes the last kana (a tap: か to が; a flick up to 小: つ to っ). Without the Japanese pack
 * (as here: the emulator has none) the kana are typed as they are, and space ends the reading.
 */
@RunWith(AndroidJUnit4::class)
class JapaneseFlickTypingTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        enabledLayouts = listOf(Cjk.JAPANESE_12KEY)
        currentLayout = Cjk.JAPANESE_12KEY
    }

    @Test
    fun tapsAndFlicksTypeTheKana() {
        val keyboard = openEditor(language = Cjk.JAPANESE_12KEY)
        val ka = keyboard.indexOfText("か")
        val na = keyboard.indexOfText("な")
        // こ (down), ん (わ up), に (な left), ち (た left), は, a tap
        keyboard.dragFrom(ka, 0f, 0.7f, 80)
        keyboard.dragFrom(keyboard.indexOfText("わ"), 0f, -0.7f, 80)
        keyboard.dragFrom(na, -0.7f, 0f, 80)
        keyboard.dragFrom(keyboard.indexOfText("た"), -0.7f, 0f, 80)
        keyboard.tapText("は")
        keyboard.assertText("こんにちは")
    }

    @Test
    fun theMarksKeyMakesAKanaVoicedOrSmall() {
        val keyboard = openEditor(language = Cjk.JAPANESE_12KEY)
        val marks = keyboard.indexOfText("\u309b")
        keyboard.tapText("か")
        keyboard.tapIndex(marks)
        keyboard.assertText("が")
        // き, つ (た up) made small with a flick up to 小, て (た right)
        keyboard.dragFrom(keyboard.indexOfText("か"), -0.7f, 0f, 80)
        keyboard.dragFrom(keyboard.indexOfText("た"), 0f, -0.7f, 80)
        keyboard.dragFrom(marks, 0f, -0.7f, 80)
        keyboard.dragFrom(keyboard.indexOfText("た"), 0.7f, 0f, 80)
        keyboard.assertText("がきって")
        keyboard.space()
        keyboard.assertText("がきって")
    }
}
