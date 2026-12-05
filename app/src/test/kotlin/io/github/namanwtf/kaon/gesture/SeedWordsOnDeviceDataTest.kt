package io.github.namanwtf.kaon.gesture

import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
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
 * What the device test `GestureTest.flickUpOnALetterInsertsAPredictedWord` relies on, with the real seed word list from the
 * app's assets and the real default predictor: in an empty field the key g has a word that starts with g, and a flick on it
 * leaves exactly that word in the field.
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
        it.flickPredictor = FlickPredictors.factory(ApplicationProvider.getApplicationContext())
        it.config.flickWords = true
    }

    @Test
    fun anEmptyFieldGivesTheKeyGAWordAndTheFlickInsertsIt() {
        val ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, 0, null, 0))
        val g = assertNotNull(words.firstOrNull { it.letter == "g" }, "the key g has a word; got ${words.map { it.letter }}")
        assertTrue(g.word.length > 1 && g.word.startsWith("g"), g.word)
        logic.onFlickWord(g.word)
        val text = ed.dump().replace("|", "").trim()
        assertTrue(text.length > 1 && text.startsWith("g", ignoreCase = true), text)
        assertEquals(g.word, text)
    }
}
