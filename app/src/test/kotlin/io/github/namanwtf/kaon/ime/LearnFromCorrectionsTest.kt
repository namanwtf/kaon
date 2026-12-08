package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ui.screens.label
import io.github.namanwtf.kaon.vault.FakeSealer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Learn from your corrections" through the real typing logic: a word fixed by hand twice the same way is corrected that way the
 * third time; undone twice, it is forgotten; never learned where nothing may be learned; listed, removable and kept sealed.
 * "seperate" is a slip Kaon 0.1.10 offers to fix but does not fix by itself, so what changes is the user's own correction.
 */
class LearnFromCorrectionsTest {

    private fun HabitsKeyboard.fixByBackspace() = field().type("it is seperate ").type("<<<<<<arate ")

    @Test
    fun aSlipFixedByBackspaceTwiceIsCorrectedTheThirdTime() {
        val kb = HabitsKeyboard()
        kb.fixByBackspace()
        assertEquals("it is separate ", kb.text)
        kb.field().type("it is seperate ")
        assertEquals("it is seperate ", kb.text, "one fix is not enough")
        kb.fixByBackspace()
        assertEquals(listOf("seperate" to "separate"), kb.pairs())
        kb.field().type("it is seperate ")
        assertEquals("it is separate ", kb.text, "fixed twice by hand: corrected the third time")
    }

    @Test
    fun aWordDeletedAndRetypedTwiceIsLearned() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.field().type("it is seperate ^separate ") }
        assertEquals(listOf("seperate" to "separate"), kb.pairs())
        kb.field().type("so seperate ")
        assertEquals("so separate ", kb.text)
    }

    @Test
    fun aBarPickInPlaceOfTheTypedWordTwiceIsLearned() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.field().type("it is seperate").pick("separate") }
        assertEquals(listOf("seperate" to "separate"), kb.pairs())
        kb.field().type("so seperate ")
        assertEquals("so separate ", kb.text)
    }

    @Test
    fun aCompletionPickedFromTheBarIsNoFix() {
        val kb = HabitsKeyboard()
        repeat(3) { kb.field().type("it is separ").pick("separate") }
        assertEquals(emptyList(), kb.pairs())
    }

    @Test
    fun undoneTwiceThePairIsForgottenAndNotMadeAgain() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        kb.field().type("it is seperate <")
        assertEquals("it is seperate", kb.text, "backspace undoes the correction")
        kb.type(" ")
        assertEquals(listOf("seperate" to "separate"), kb.pairs(), "one undo keeps it")
        kb.field().type("it is seperate ")
        assertEquals("it is separate ", kb.text)
        kb.type("< ")
        assertEquals(emptyList(), kb.pairs(), "the second undo forgets it")
        kb.field().type("it is seperate ")
        assertEquals("it is seperate ", kb.text, "an undone correction is not made again")
    }

    @Test
    fun aShorthandWordTheUserKeepsTypingStaysTheirs() {
        // without the typing on purpose, the same two fixes teach the pair: what keeps gng below is the user's own use of it
        val fresh = HabitsKeyboard(shorthand = false)
        repeat(2) { fresh.field().type("im gng <<<<oing now ") }
        assertEquals(listOf("gng" to "going"), fresh.pairs(), "fixed by hand twice: learned")
        val kb = HabitsKeyboard(shorthand = false)
        repeat(9) { kb.field().type("im gng now ") }
        repeat(2) { kb.field().type("im gng <<<<oing now ") }
        assertEquals(emptyList(), kb.pairs(), "gng is a word the user types on purpose")
        kb.field().type("so gng ")
        assertEquals("so gng ", kb.text)
    }

    @Test
    fun aShortFormFixedByHandTwiceIsLearned() {
        for (shorthand in listOf(true, false)) {
            val byDelete = HabitsKeyboard(shorthand = shorthand)
            repeat(2) { byDelete.field().type("tell me abt ^about it ") }
            assertEquals(listOf("abt" to "about"), byDelete.pairs(), "deleted and retyped twice (shorthand $shorthand)")
            assertFalse(byDelete.store.dictionaryNow("en").isLearnedWord("abt"), "the typings that were fixed are no use of abt")
            byDelete.field().type("what abt it ")
            assertEquals("what about it ", byDelete.text, "the user's own pair wins over the shorthand list")
            val byBackspace = HabitsKeyboard(shorthand = shorthand)
            repeat(2) { byBackspace.field().type("im gng <<<<oing home ") }
            assertEquals(listOf("gng" to "going"), byBackspace.pairs(), "backspaced and retyped twice (shorthand $shorthand)")
        }
    }

    @Test
    fun aPairTheKeyboardAppliesAndTheUserKeepsIsRenewed() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        fun weight() = String(kb.store.dictionaryNow("en").serialize(), Charsets.UTF_8).lines()
            .first { it.startsWith("C\tseperate\tseparate\t") }.split('\t')[3].toFloat()
        val learned = weight()
        kb.field().type("it is seperate ")
        assertEquals("it is separate ", kb.text)
        assertTrue(weight() > learned, "made and kept: used, so it does not decay away")
    }

    @Test
    fun aWordWithACapitalGetsThePairInItsCaseAndCapitalsAreLeftAlone() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        kb.field().type("Seperate ")
        assertEquals("Separate ", kb.text, "at the start of a sentence")
        kb.field().type("it is Seperate ")
        assertEquals("it is Separate ", kb.text, "in the middle of one")
        kb.field().type("it is SEPERATE ")
        assertEquals("it is SEPERATE ", kb.text, "all capitals: as typed")
    }

    @Test
    fun aWordOfTheDictionaryIsOnlyOfferedTheUsersPair() {
        val kb = HabitsKeyboard(language = "es_qwerty")
        repeat(2) { kb.field().type("va muy abrigado <<a ") }
        assertEquals(listOf("abrigado" to "abrigada"), kb.pairs("es"), "a gender ending fixed twice")
        kb.field().type("mi hermano va abrigado")
        assertEquals("abrigada", kb.bar.getOrNull(1)?.text, "offered first: ${kb.bar}")
        kb.type(" ")
        assertEquals("mi hermano va abrigado ", kb.text, "a word of the dictionary is never changed by the user's pair")
    }

    @Test
    fun anEnglishPairIsMadeWithSpanishOnToo() {
        val kb = HabitsKeyboard(careful = true)
        kb.logic.enabledLanguages = listOf("en_qwerty", "es_qwerty")
        kb.field().type("so rato ")
        assertEquals("so rato ", kb.text, "a Spanish word: left as typed")
        repeat(2) { kb.field().type("so rato <<<te ") }
        assertEquals(listOf("rato" to "rate"), kb.pairs(), "taught while writing English")
        kb.field().type("so rato ")
        assertEquals("so rate ", kb.text, "\"rato\" is a Spanish word, but the pair is an English one, made as taught")
    }

    @Test
    fun removingAllCorrectionsAlsoForgetsTheFixesSeenOnce() {
        val store = PredictionTestSupport.store()
        val kb = HabitsKeyboard(store)
        repeat(2) { kb.fixByBackspace() }
        kb.field().type("so probly <<<<<obably ")
        assertEquals(1, KaonLearnedDataActions(store).clearCorrections())
        assertEquals(emptyList(), kb.pairs())
        kb.field().type("so probly <<<<<obably ")
        assertEquals(emptyList(), kb.pairs(), "the fix seen once before Remove all is forgotten too: one fix after is not two")
    }

    @Test
    fun anUndoneCorrectionIsRememberedWithLearningOnAlsoWithoutCarefulAutoCorrect() {
        val on = HabitsKeyboard(shorthand = false)
        on.field().type("good nite ")
        assertEquals("good note ", on.text, "0.1.10 turns nite into note")
        on.type("< ")
        assertEquals("good nite ", on.text)
        on.field().type("good nite ")
        assertEquals("good nite ", on.text, "the correction the user undid is not made again")
        assertTrue(on.store.dictionaryNow("en").isReverted("nite", "note"), "remembered with the undone corrections")
        val off = HabitsKeyboard(shorthand = false, corrections = false)
        off.field().type("good nite < ")
        assertFalse(off.store.dictionaryNow("en").isReverted("nite", "note"), "off: as in 0.1.10, only Careful auto-correct remembers it")
    }

    @Test
    fun nothingIsLearnedInPasswordIncognitoOrNoLearningFieldsNorWhileNeverLearnIsOn() {
        val fields = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD to EditorInfo.IME_ACTION_DONE,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD to EditorInfo.IME_ACTION_DONE,
            InputType.TYPE_CLASS_TEXT to (EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
        )
        for ((type, options) in fields) {
            val kb = HabitsKeyboard()
            repeat(3) { kb.field(type, options).type("it is seperate <<<<<<arate ") }
            assertEquals(emptyList(), kb.pairs(), "nothing learned in a field of type $type options $options")
        }
        val never = HabitsKeyboard()
        never.logic.config.incognitoForce = true
        repeat(3) { never.fixByBackspace() }
        assertEquals(emptyList(), never.pairs(), "nothing learned while Never learn is on")
    }

    @Test
    fun theSettingOffLearnsNothing() {
        val kb = HabitsKeyboard(corrections = false)
        repeat(3) { kb.fixByBackspace() }
        assertEquals(emptyList(), kb.pairs())
        kb.field().type("it is seperate ")
        assertEquals("it is seperate ", kb.text)
    }

    @Test
    fun thePairsAreListedRemovableOneByOneAndCleared() {
        val store = PredictionTestSupport.store()
        val kb = HabitsKeyboard(store)
        repeat(2) { kb.fixByBackspace() }
        repeat(2) { kb.field().type("so probly <<<<<obably ") }
        val list = store.learnedWordList().filter { it.fixedTo != null }
        assertEquals(listOf(LearnedWord("en", "probly", fixedTo = "probably"), LearnedWord("en", "seperate", fixedTo = "separate")), list)
        val settings = SettingsLearnedDataActions(KaonLearnedDataActions(store))
        val items = settings.learnedWords()!!.filter { it.fixedTo != null }
        assertEquals(listOf("probly → probably", "seperate → separate"), items.map { it.label() })
        assertTrue(settings.forget(items.first { it.word == "seperate" }) is io.github.namanwtf.kaon.ui.state.DataActionResult.Done)
        assertEquals(listOf("probly" to "probably"), kb.pairs())
        assertEquals(null, store.dictionaryNow("en").correctionFor("seperate"), "a removed pair is not used")
        KaonLearnedDataActions(store).clearAll()
        assertEquals(emptyList(), kb.pairs(), "Clear learned words clears them")
    }

    @Test
    fun holdingTheCorrectedWordOnTheBarForgetsThePair() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        kb.field().type("it is seperate")
        val slot = kb.bar.indexOfFirst { it.text == "separate" }
        assertTrue(slot > 0 && kb.bar[slot].autoCorrect, "the user's correction is the auto-correction: ${kb.bar}")
        kb.type("{L$slot}")
        assertEquals(emptyList(), kb.pairs())
    }

    @Test
    fun thePairsSurviveTheSealedFileAndAreWrittenAsTheirOwnLineType() {
        val dir = PredictionTestSupport.tempDir()
        val sealer = FakeSealer()
        val store = UserDictionaryStore(dir, PredictionTestSupport.ManualScheduler(), 30_000L, sealer = sealer)
        val kb = HabitsKeyboard(store)
        repeat(2) { kb.fixByBackspace() }
        store.saveNow()
        val plain = String(store.dictionaryNow("en").serialize(), Charsets.UTF_8)
        assertTrue(plain.lines().any { it.startsWith("C\tseperate\tseparate\t") }, plain)
        val again = UserDictionaryStore(dir, PredictionTestSupport.ManualScheduler(), 30_000L, sealer = sealer)
        assertEquals("separate", again.dictionary("en").correctionFor("seperate"))
        assertTrue(dir.walkTopDown().filter { it.isFile }.none { String(it.readBytes(), Charsets.ISO_8859_1).contains("seperate") }, "sealed on the disk")
    }

    @Test
    fun aLearnedPairNeverChangesAWordInAPersonalDetailField() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        kb.field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS).type("seperate ")
        assertEquals("seperate ", kb.text, "a postal address field (auto-correct is on there) keeps the word")
        kb.field().type("it is seperate ")
        assertEquals("it is separate ", kb.text)
    }

    @Test
    fun aLearnedPairNeverChangesALearnedName() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.fixByBackspace() }
        val user = kb.store.dictionaryNow("en")
        repeat(3) { user.learnTypedWord("Seperate", false) }
        assertTrue(user.isLearnedName("seperate"))
        kb.field().type("hi seperate ")
        assertEquals("hi seperate ", kb.text, "a learned name is never changed by a learned pair")
    }

    @Test
    fun aCorrectionLearnedInMemoryOnlyOnceIsNotWritten() {
        val store = PredictionTestSupport.store()
        val kb = HabitsKeyboard(store)
        kb.fixByBackspace()
        assertFalse(String(store.dictionaryNow("en").serialize(), Charsets.UTF_8).contains("seperate\tseparate"), "a pair seen once stays in memory")
    }
}
