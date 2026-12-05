package io.github.namanwtf.kaon.ime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ElisionTest {
    @Test
    fun splitsKnownHeadsOnly() {
        val p = assertNotNull(Elision.split("l'homme", "fr"))
        assertEquals("l'", p.head)
        assertEquals("homme", p.tail)
        assertEquals("qu'", Elision.split("qu'il", "fr")!!.head)
        assertEquals("dell'", Elision.split("dell'arte", "it")!!.head)
        assertEquals("L’", Elision.split("L’ami", "fr")!!.head)
        assertEquals("", Elision.split("l'", "fr")!!.tail)
    }

    @Test
    fun otherWordsAndLanguagesAreLeftWhole() {
        assertNull(Elision.split("aujourd'hui", "fr"))
        assertNull(Elision.split("don't", "fr"))
        assertNull(Elision.split("hello", "fr"))
        assertNull(Elision.split("l'homme", "en"))
        assertNull(Elision.split("don't", "en"))
        assertNull(Elision.split("'quoted", "fr"))
    }

    @Test
    fun contentDropsTheHead() {
        assertEquals("homme", Elision.content("l'homme", "fr"))
        assertEquals("homme", Elision.content("homme", "fr"))
        assertEquals("l'homme", Elision.content("l'homme", "en"))
    }

    @Test
    fun layoutIdsMapToDictionaryLanguages() {
        assertEquals("en", KdicDictionaries.languageOf("en_qwerty"))
        assertEquals("de", KdicDictionaries.languageOf("de-CH_qwertz"))
        assertEquals("nb", KdicDictionaries.languageOf("no_qwerty"))
        assertEquals("he", KdicDictionaries.languageOf("iw_standard"))
        assertEquals("fr", KdicDictionaries.languageOf("fr"))
    }
}

class LearnedDataActionsTest {
    @Test
    fun theDefaultDoesNothing() {
        val a = LearnedDataActions.NONE
        a.clearAll()
        a.exportTo(ByteArrayOutputStream())
        assertEquals(0, a.importFrom(ByteArrayInputStream(ByteArray(0))))
        assertEquals(0, a.learnedWordCount())
    }

    @Test
    fun theRealActionsActOnTheKeyboardsStore() {
        val store = PredictionTestSupport.store()
        val actions: LearnedDataActions = KaonLearnedDataActions(store)
        assertEquals(2, actions.importFrom(ByteArrayInputStream("alpha\nbeta\n".toByteArray())))
        assertEquals(2, actions.learnedWordCount())
        // the keyboard's own dictionary object sees it at once
        assertEquals(listOf("alpha", "beta"), store.dictionary("en").learnedWords())
        val out = ByteArrayOutputStream()
        actions.exportTo(out)
        actions.clearAll()
        assertEquals(0, actions.learnedWordCount())
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        assertEquals(2, actions.importFrom(ByteArrayInputStream(out.toByteArray())))
        assertEquals(listOf("alpha", "beta"), store.dictionary("en").learnedWords())
    }
}
