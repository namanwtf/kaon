package io.github.namanwtf.kaon.gesture

import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.AssetDictionarySource
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicFlickPredictor
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What the device tests in `GestureTest` rely on, with the real dictionaries from the app's assets and the real engine's
 * predictor: in an empty field the key t has a word that starts with t by default (`flickUpOnALetterInsertsAPredictedWord`),
 * the key g has one with "Fill every key with a word" on (`withFillEveryKeyAKeyWithoutContextStillGetsAWord`), and a flick
 * leaves exactly that word in the field. The default factory is the engine's predictor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeedWordsOnDeviceDataTest {
    private class NoSuggestions : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {}
    }

    private val words = ArrayList<FlickWord>()
    private val logic = InputLogic(NoSuggestions(), object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
        override fun onFlickWords(words: List<FlickWord>) { this@SeedWordsOnDeviceDataTest.words.clear(); this@SeedWordsOnDeviceDataTest.words += words }
    }).also {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(FlickPredictors.factory(context) is KdicFlickPredictor, "the engine's predictor is the default")
        val dicts = KdicDictionaries(AssetDictionarySource(context.assets))
        dicts.get("en_qwerty")
        val store = UserDictionaryStore(java.nio.file.Files.createTempDirectory("kaon-flick").toFile())
        it.flickPredictor = KdicFlickPredictor(dicts, store, NoFlickWords)
        it.config.flickWords = true
    }

    @Test
    fun anEmptyFieldGivesTheKeyGAWordAndTheFlickInsertsIt() {
        // the 0.1.6 rule ("Fill every key with a word") puts a word on g; the contextual default only on keys with a common
        // first word of a message (the next test)
        logic.flickPredictor?.setFillEveryKey(true)
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(SENTENCES, 0, null, 0))
        val g = assertNotNull(words.firstOrNull { it.letter == "g" }, "the key g has a word; got ${words.map { it.letter }}")
        assertTrue(g.word.length > 1 && g.word.startsWith("g", ignoreCase = true), g.word)
        assertTrue(g.word[0].isUpperCase(), "an empty field is the start of a sentence: ${g.word}")
        logic.onFlickWord(g.word)
        val text = ed.dump().replace("|", "").trim()
        assertTrue(text.length > 1 && text.startsWith("g", ignoreCase = true), text)
        assertEquals(g.word, text)
    }

    @Test
    fun anEmptyFieldGivesTheKeyTTheAndTheFlickInsertsIt() {
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(SENTENCES, 0, null, 0))
        val t = assertNotNull(words.firstOrNull { it.letter == "t" }, "the key t has a word; got ${words.map { it.letter }}")
        assertEquals("The", t.word)
        assertTrue(words.none { it.letter == "z" || it.letter == "x" }, "no common first word there: ${words.map { it.word }}")
        logic.onFlickWord(t.word)
        assertEquals("The", ed.dump().replace("|", "").trim())
    }

    @Test
    fun aFieldThatDoesNotCapitaliseSentencesGetsLowerCaseWords() {
        // the keyboard does not shift there either (no capitalisation flag in the field's input type)
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, 0, null, 0))
        assertEquals("the", words.firstOrNull { it.letter == "t" }?.word, words.toString())
        // nor where the user switched auto-capitalisation off
        logic.config.autoCapitalise = false
        logic.startInput(FakeTextEditor(), InputProfile.from(SENTENCES, 0, null, 0))
        assertEquals("the", words.firstOrNull { it.letter == "t" }?.word, words.toString())
    }

    private companion object {
        const val SENTENCES = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
