package io.github.namanwtf.kaon.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.kaon.ime.cjk.Cjk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Korean on the real keyboard (docs/CJK.md): the 2-set layout composes the jamo it is tapped into syllables in the field,
 * backspace takes back one key inside a syllable, and shift types a doubled consonant. Without the Korean pack (as here: the
 * emulator has none), Hangul types as on any keyboard, without suggestions.
 */
@RunWith(AndroidJUnit4::class)
class KoreanTypingTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        enabledLayouts = listOf(Cjk.KOREAN)
        currentLayout = Cjk.KOREAN
    }

    @Test
    fun typesAKoreanWord() {
        val keyboard = openEditor(language = Cjk.KOREAN)
        keyboard.type("ㅎㅏㄴㄱㅡㄹ")
        keyboard.assertText("한글")
        keyboard.space()
        keyboard.type("ㅇㅏㄴㄴㅕㅇ")
        keyboard.assertText("한글 안녕")
    }

    @Test
    fun backspaceTakesBackOneKeyAndShiftDoublesAConsonant() {
        val keyboard = openEditor(language = Cjk.KOREAN)
        keyboard.type("ㄱㅏㅂㅅ")
        keyboard.assertText("값")
        keyboard.backspace()
        keyboard.assertText("갑")
        keyboard.backspace()
        keyboard.assertText("가")
        // shift on ㄱ types ㄲ (a final of 가 for a moment), and the vowel after it takes it on: 가 then 까
        keyboard.shift()
        keyboard.tapText("ㄱ")
        keyboard.type("ㅏ")
        keyboard.assertText("가까")
    }
}
