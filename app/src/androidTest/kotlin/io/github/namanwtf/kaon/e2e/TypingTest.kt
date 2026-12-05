package io.github.namanwtf.kaon.e2e

import android.text.InputType
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.namanwtf.kaon.keyboard.LayerKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tapping keys on the real keyboard types the right text into a real field: letters and spaces, punctuation, shift,
 * automatic capitalisation, backspace, the symbols page and the number row.
 */
@RunWith(AndroidJUnit4::class)
class TypingTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule()

    @Test
    fun typesHelloWorld() {
        val keyboard = openEditor()
        keyboard.type("hello world")
        keyboard.assertText("hello world")
    }

    @Test
    fun typesSeveralWordsAndPunctuation() {
        val keyboard = openEditor()
        keyboard.type("hi, the quick brown fox.")
        keyboard.assertText("hi, the quick brown fox.")
    }

    @Test
    fun shiftCapitalisesOneLetter() {
        val keyboard = openEditor()
        keyboard.type("Hello")
        keyboard.assertText("Hello")
    }

    @Test
    fun shiftIsUsedUpAfterOneLetter() {
        val keyboard = openEditor()
        keyboard.shift()
        keyboard.tapText("a")
        keyboard.tapText("b")
        keyboard.assertText("Ab")
    }

    @Test
    fun sentenceFieldStartsWithACapital() {
        val keyboard = openEditor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        keyboard.type("hello")
        keyboard.assertText("Hello")
    }

    @Test
    fun allCapsFieldTypesCapitals() {
        val keyboard = openEditor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        keyboard.type("abc")
        keyboard.assertText("ABC")
    }

    @Test
    fun backspaceDeletesTheLastLetters() {
        val keyboard = openEditor()
        keyboard.type("hello")
        keyboard.backspace()
        keyboard.backspace()
        keyboard.assertText("hel")
    }

    @Test
    fun backspaceCrossesWordsAndStopsAtTheStart() {
        val keyboard = openEditor()
        keyboard.type("hi there")
        keyboard.backspace()
        keyboard.backspace()
        keyboard.backspace()
        keyboard.backspace()
        keyboard.backspace()
        keyboard.backspace()
        keyboard.assertText("hi")
        keyboard.backspace()
        keyboard.backspace()
        keyboard.backspace()
        keyboard.assertText("")
    }

    @Test
    fun symbolsPageTypesSymbolsAndComesBack() {
        val keyboard = openEditor()
        keyboard.switchLayer(LayerKind.SYMBOLS1)
        keyboard.tapText("@")
        keyboard.tapText("#")
        keyboard.tapText("1")
        keyboard.switchLayer(LayerKind.LETTERS)
        keyboard.tapText("a")
        keyboard.assertText("@#1a")
    }

    @Test
    fun numberRowTypesDigits() {
        val keyboard = openEditor()
        keyboard.setNumberRow(true)
        keyboard.type("1234567890")
        keyboard.assertText("1234567890")
        keyboard.type("ab")
        keyboard.assertText("1234567890ab")
    }

    @Test
    fun numberRowCanBeSwitchedOffAgain() {
        val keyboard = openEditor()
        keyboard.setNumberRow(true)
        keyboard.tapText("7")
        keyboard.setNumberRow(false)
        keyboard.type("hi")
        keyboard.assertText("7hi")
    }
}
