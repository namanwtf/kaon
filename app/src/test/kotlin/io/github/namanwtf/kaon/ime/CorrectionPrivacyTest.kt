package io.github.namanwtf.kaon.ime

import android.text.InputType
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.prediction.UserDictionary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What "Learn from your corrections" must never learn: names (of the dictionary, learned, or written with a capital in the
 * middle of a sentence), email addresses, phone numbers, web addresses, numbers and postal addresses, nor anything typed in an
 * email, phone, web address, postal address or person-name field; a mistyped name or word fixed by hand is not learned from
 * the typings that were fixed, a slip fixed again and again is unlearned, and a name or word the user uses on purpose is kept.
 */
class CorrectionPrivacyTest {
    private val en: KdicDictionary = File("src/main/assets/dicts/en.kdic").inputStream().use { KdicDictionary.read(it) }

    // ---- rule 1: no names, no personal details, no personal fields ----

    @Test
    fun aPairWithANameOnEitherSideIsNeverLearned() {
        val user = UserDictionary()
        assertFalse(CorrectionRules.worthLearning("londn", "london", "in", false, en, user), "a proper noun of the dictionary")
        assertFalse(CorrectionRules.worthLearning("Londn", "London", null, false, en, user), "a proper noun of the dictionary at a sentence start")
        assertFalse(CorrectionRules.worthLearning("Seperate", "separate", "hi", false, en, user), "a capital in the middle of a sentence")
        assertFalse(CorrectionRules.worthLearning("seperate", "Separate", "hi", false, en, user), "a capital in the middle of a sentence")
        repeat(3) { user.learnTypedWord("Priya", false) }
        repeat(2) { user.learnTypedWord("Priyaa", false) }
        assertTrue(user.isLearnedName("priya"))
        assertFalse(CorrectionRules.worthLearning("priay", "priya", null, false, en, user), "a learned name")
        assertTrue(CorrectionRules.worthLearning("seperate", "separate", "it", false, en, user), "an ordinary slip is learned")
        assertTrue(CorrectionRules.worthLearning("im", "I'm", "so", false, en, user), "I'm is no name")
    }

    @Test
    fun aPairWithAnEmailPhoneWebAddressNumberOrPostalAddressIsNeverLearned() {
        val user = UserDictionary()
        for ((t, m) in listOf(
            "naman@gmial.com" to "naman@gmail.com", "9876543201" to "9876543210", "www.kaon.ap" to "www.kaon.app",
            "12" to "21", "221b" to "221B", "flat12" to "flat 12", "gmial.com" to "gmail.com", "+9198765" to "+9198756",
            // a digit in a word: these pass every other rule (a dictionary word meant, one letter off), only the shape stops them
            "th3" to "the", "c0ol" to "cool",
        )) {
            assertFalse(CorrectionRules.worthLearning(t, m, "my", false, en, user), "$t -> $m")
        }
    }

    @Test
    fun nothingIsLearnedFromFixesInPersonalDetailOrNameFields() {
        val fields = mapOf(
            "email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            "web email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS),
            "web address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI),
            "postal address" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS),
            "person name" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME),
            "phone" to InputType.TYPE_CLASS_PHONE,
        )
        for ((name, type) in fields) {
            val kb = HabitsKeyboard()
            repeat(3) {
                kb.field(type).type("seperate <<<<<<arate ")
                kb.field(type).type("seperate ^separate ")
            }
            assertEquals(emptyList(), kb.pairs(), "nothing learned in a $name field")
        }
    }

    @Test
    fun aFixInsideAnEmailAddressTypedInATextFieldIsNotLearned() {
        val kb = HabitsKeyboard()
        repeat(3) { kb.field().type("mail naman@gmial.com <<<<<<<<ail.com ") }
        assertEquals(emptyList(), kb.pairs())
    }

    @Test
    fun aMistypedNameFixedInTheMiddleOfASentenceIsNoPair() {
        val kb = HabitsKeyboard()
        repeat(3) { kb.field().type("hi Priay <<<<iya ") }
        assertEquals(emptyList(), kb.pairs())
    }

    @Test
    fun aNameTypedInLowerCaseIsNeverTheMeantWord() {
        val kb = HabitsKeyboard()
        repeat(3) { kb.field().type("hi zarina ") }
        assertTrue(kb.store.dictionaryNow("en").isLearnedWord("zarina"), "learned as a word, written in lower case")
        repeat(2) { kb.field().type("hi zarnia <<<<ina ") }
        assertEquals(emptyList(), kb.pairs(), "a learned word that is no word of the dictionary is never the meant side")
        assertFalse(CorrectionRules.worthLearning("zarnia", "zarina", "hi", false, en, kb.store.dictionaryNow("en")))
    }

    @Test
    fun devanagariWithItsVowelSignsIsLearnedLikeAnyOtherScript() {
        val hi: KdicDictionary = File("src/main/assets/dicts/hi.kdic").inputStream().use { KdicDictionary.read(it) }
        assertTrue(hi.contains("किताब"))
        assertFalse(hi.contains("कितब"))
        // "ि" and "ा" are combining spacing marks (Mc), as in most Devanagari words
        assertTrue(CorrectionRules.worthLearning("कितब", "किताब", "मेरी", false, hi, UserDictionary()), "a Hindi slip fixed by hand")
    }

    @Test
    fun anImportedBackupKeepsOnlyThePairsTheRulesAccept() {
        val dir = PredictionTestSupport.tempDir()
        val store = UserDictionaryStore(dir, PredictionTestSupport.ManualScheduler(), 30_000L)
        store.correctionCheck = { _ -> { typed, meant, imported -> CorrectionRules.importable(typed, meant, en, imported) } }
        val backup = UserDictionary()
        for ((t, m) in listOf("seperate" to "separate", "they" to "the", "londn" to "london", "zarnia" to "zarina", "abt" to "about")) {
            repeat(2) { backup.learnCorrection(t, m) }
        }
        assertEquals(5, backup.correctionCount, "a hostile or old backup may hold any pair")
        val n = store.importFrom(backup.serialize().inputStream())
        assertEquals(0, n)
        assertEquals(
            listOf("abt" to "about", "seperate" to "separate"),
            store.dictionary("en").correctionPairs(),
            "a common typed word, a name and a word of no dictionary are dropped",
        )
        // no check (no dictionary to check with): as before
        val plain = UserDictionaryStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 30_000L)
        plain.importFrom(backup.serialize().inputStream())
        assertEquals(5, plain.dictionary("en").correctionCount)
    }

    @Test
    fun theExportSaysItHoldsYourCorrectionsInPlainText() {
        val strings = File("src/main/res/values/strings_ui.xml").readText()
        val summary = Regex("<string name=\"ui_priv_export_summary\">([^<]*)</string>").find(strings)!!.groupValues[1]
        assertTrue("your own corrections" in summary && "plain text" in summary, summary)
    }

    // ---- rule 2: a mistyped name or word fixed by hand is not learned; a name or word used on purpose is kept ----

    @Test
    fun aMistypedNameFixedByHandEveryTimeIsNeverLearned() {
        val kb = HabitsKeyboard()
        repeat(3) { kb.field().type("hi Priay <<<<iya ") }
        val user = kb.store.dictionaryNow("en")
        assertFalse(user.isLearnedWord("priay"), "every sighting was fixed: no word of the user's")
        assertTrue(kb.store.learnedWordList().none { it.word.equals("priay", ignoreCase = true) }, "not in the list in Settings")
        kb.field().type("hi Prya ^Priya ")
        kb.field().type("hi Prya ^Priya ")
        assertFalse(user.isLearnedWord("prya"), "deleted and retyped: not learned either")
    }

    @Test
    fun aLearnedNameIsNeverForgottenByAFix() {
        val kb = HabitsKeyboard()
        repeat(5) { kb.field().type("hi Naman ") }
        val u = kb.store.dictionaryNow("en")
        assertTrue(u.isLearnedName("naman"))
        kb.field().type("hi Naman ^Aman ")
        assertEquals("hi Aman ", kb.text)
        assertTrue(u.isLearnedWord("naman"), "typed five times on purpose: kept when Aman is written instead")
        repeat(3) { kb.field().type("hi Priya ") }
        repeat(3) { kb.field().type("hi Piya ") }
        kb.field().type("hi Piya").pick("Priya")
        assertTrue(u.isLearnedWord("piya"), "one tap on Priya keeps Piya")
        assertTrue(u.isLearnedWord("priya") || en.contains("priya"), "Priya kept (or a name of the dictionary)")
    }

    @Test
    fun switchingBetweenSimilarNamesForgetsNeither() {
        val kb = HabitsKeyboard()
        val u = kb.store.dictionaryNow("en")
        for ((a, b) in listOf("Arun" to "Arjun", "Aman" to "Naman", "Rahil" to "Rahul")) {
            repeat(2) { kb.field().type("hi $a ") }
            repeat(2) { kb.field().type("hi $b ") }
            repeat(3) {
                kb.field().type("hi $a ^$b ")
                kb.field().type("hi $b ^$a ")
                kb.field().type("hi $a " + "<".repeat(a.length + 1) + "$b ")
            }
            // a name the dictionary has is not learned at all; every other one stays learned
            for (n in listOf(a, b)) assertTrue(u.isLearnedWord(n.lowercase()) || en.contains(n.lowercase()), "$n kept")
        }
        assertEquals(emptyList(), kb.pairs(), "names are never learned into pairs")
    }

    @Test
    fun aSlipIsUnlearnedOnlyWhenFixedTwiceAndOneKeyFromADictionaryWord() {
        val kb = HabitsKeyboard(autoCorrect = false)
        val u = kb.store.dictionaryNow("en")
        repeat(2) { kb.field().type("so separste ") } // left in the text twice: learned, as in 0.1.10
        assertTrue(u.isLearnedWord("separste"))
        kb.field().type("so separste").pick("separate")
        assertTrue(u.isLearnedWord("separste"), "fixed once: kept")
        kb.field().type("so separste").pick("separate")
        assertFalse(u.isLearnedWord("separste"), "the same slip fixed twice, one key from separate: no word of the user's")
        // not one key away from a word: kept, however often fixed
        repeat(2) { kb.field().type("so seperatte ") }
        repeat(3) { kb.field().type("so seperatte").pick("separate") }
        assertTrue(u.isLearnedWord("seperatte"), "not a slip of one key: the user may mean it")
    }

    @Test
    fun aSlipUnlearnedBeforeTheFileIsReadDoesNotComeBackFromIt() {
        val dir = PredictionTestSupport.tempDir()
        val first = UserDictionaryStore(dir, PredictionTestSupport.ManualScheduler(), 30_000L)
        repeat(2) { first.dictionary("en").learnTypedWord("separste", false) }
        first.changed("en")
        first.saveNow()
        val store = UserDictionaryStore(dir, PredictionTestSupport.ManualScheduler(), 30_000L)
        val now = store.dictionaryNow("en") // the file is not read yet
        repeat(2) { now.learnTypedWord("separste", false) }
        assertTrue(store.unlearnSlip("en", "separste"))
        assertFalse(store.dictionary("en").isLearnedWord("separste"), "merged in by the same rule: not back from the file")
    }

    @Test
    fun aWordTypedOnlyAtTheStartOfSentencesIsKeptWhenRewrittenOnce() {
        val kb = HabitsKeyboard()
        kb.provider.onLearnNames(true)
        repeat(6) { kb.field().type("Zorbly is here ") }
        val u = kb.store.dictionaryNow("en")
        assertTrue(u.isLearnedWord("zorbly"))
        kb.field().type("Zorbly ^okay ")
        assertTrue(u.isLearnedWord("zorbly"), "typed six times on purpose, rewritten once: kept")
        // Hinglish words that start a sentence, with the default settings
        for (w in listOf("Accha", "Bhai")) {
            val hinglish = HabitsKeyboard()
            repeat(6) { hinglish.field().type("$w I am late ") }
            hinglish.field().type("$w ^okay ")
            assertTrue(hinglish.store.dictionaryNow("en").isLearnedWord(w), "\"$w\" typed six times, rewritten once: kept")
        }
        // lengthened by going back into it
        val edit = HabitsKeyboard(autoCorrect = false)
        repeat(6) { edit.field().type("Zorbly is here ") }
        edit.field().type("Zorbly <<ies ")
        assertTrue(edit.store.dictionaryNow("en").isLearnedWord("zorbly"), "typed six times, edited once: kept")
    }

    @Test
    fun aLearnedNameInAFileNotReadYetIsNeverForgottenByASlip() {
        val dir = PredictionTestSupport.tempDir()
        val first = PredictionTestSupport.store(dir)
        repeat(5) { first.dictionary("en").learnTypedWord("Rina", false) }
        assertTrue(first.dictionary("en").isLearnedName("rina"))
        first.changed("en")
        first.saveNow()
        val scheduler = PredictionTestSupport.ManualScheduler()
        val store = PredictionTestSupport.store(dir, scheduler)
        assertFalse(store.dictionaryNow("en").isLearnedName("rina"), "not read yet: the name check here cannot see it")
        store.unlearnSlip("en", "Rina")
        scheduler.runAll()
        assertTrue(store.dictionary("en").isLearnedName("rina"), "checked again against the file: a learned name is never forgotten by a fix")
    }

    @Test
    fun aSlipNotedWhileLearningIsOffIsNeverAppliedLater() {
        val dir = PredictionTestSupport.tempDir()
        val first = PredictionTestSupport.store(dir)
        repeat(2) { first.dictionary("en").learnTypedWord("separste", false) }
        first.changed("en")
        first.saveNow()
        val scheduler = PredictionTestSupport.ManualScheduler()
        val store = PredictionTestSupport.store(dir, scheduler)
        store.dictionaryNow("en") // not read yet
        store.learningEnabled = false
        assertFalse(store.unlearnSlip("en", "separste"))
        store.learningEnabled = true
        scheduler.runAll()
        assertTrue(store.dictionary("en").isLearnedWord("separste"), "noted in a field that learns nothing: dropped, not applied later")
    }

    @Test
    fun aPairIntoAWordOfAnotherEnabledLanguageIsLearnedButNeverIntoALearnedWord() {
        val es: KdicDictionary = File("src/main/assets/dicts/es.kdic").inputStream().use { KdicDictionary.read(it) }
        assertFalse(CorrectionRules.worthLearning("graicas", "gracias", "muchas", false, en, UserDictionary()), "English alone")
        assertTrue(CorrectionRules.worthLearning("graicas", "gracias", "muchas", false, en, UserDictionary(), listOf(es)), "with Spanish on")
        val kb = HabitsKeyboard(careful = true, autoCorrect = false)
        kb.logic.enabledLanguages = listOf("en_qwerty", "es_qwerty")
        repeat(2) { kb.field().type("muchas graicas <<<<<cias ") }
        assertEquals(listOf("graicas" to "gracias"), kb.pairs(), "fixed by hand twice into a Spanish word while writing English")
        // still never a word only learned (a name typed in lower case), in either language
        repeat(3) { kb.field().type("hi zarina ") }
        repeat(2) { kb.field().type("hi zarnia <<<<ina ") }
        assertFalse(kb.pairs().any { it.second == "zarina" })
    }

    @Test
    fun anImportIsCheckedWithDictionariesReadForItAndTheKeyboardsStay() {
        val words = KdicDictionaries(PredictionTestSupport.source)
        words.get("en_qwerty")
        words.getOthers("en", listOf("es", "fr", "de"))
        val held = listOf("es", "fr", "de").map { words.peekOther(it) }
        assertTrue(held.all { it != null })
        KaonPrediction.importCheck(words, "it", listOf("it_qwerty", "pt_qwerty"))
        assertEquals(held, listOf("es", "fr", "de").map { words.peekOther(it) }, "the keyboard's other languages are all still held")
        assertTrue(words.peek("en_qwerty") != null)
        val enCheck = KaonPrediction.importCheck(words, "en", listOf("en_qwerty", "es_qwerty"))
        assertTrue(enCheck("graicas", "gracias", UserDictionary()), "a word of another enabled language")
        assertFalse(enCheck("zarnia", "zarina", UserDictionary()), "a word of no dictionary")
        assertTrue(enCheck("seperate", "separate", UserDictionary()))
    }

    @Test
    fun aWordAlsoUsedOnPurposeIsKeptWhenFixed() {
        val kb = HabitsKeyboard()
        repeat(9) { kb.field().type("hi Priay ") }
        repeat(3) { kb.field().type("hi Priay <<<<iya ") }
        assertTrue(kb.store.dictionaryNow("en").isLearnedWord("priay"), "typed nine times without a fix: the user means it")
    }

    @Test
    fun withTheSettingOffNothingIsUnlearnedAsIn0110() {
        val kb = HabitsKeyboard(corrections = false)
        repeat(2) { kb.field().type("hi Priay <<<<iya ") }
        assertTrue(kb.store.dictionaryNow("en").isLearnedWord("priay"), "0.1.10 counts every committed word")
    }
}
