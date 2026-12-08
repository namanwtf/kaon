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
 * email, phone, web address, postal address or person-name field; and a mistyped name or word fixed by hand is unlearned
 * unless the user also uses it on purpose.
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

    // ---- rule 2: a slip fixed by hand is unlearned ----

    @Test
    fun aMistypedNameLearnedOnlyFromSlipsIsForgottenWhenFixedByBackspace() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.field().type("hi Priay ") }
        val user = kb.store.dictionaryNow("en")
        assertTrue(user.isLearnedWord("priay"), "learned from two typings (0.1.10 too)")
        kb.field().type("hi Priay <<<<iya ")
        assertFalse(user.isLearnedWord("priay"), "fixed by hand: no word of the user's")
        assertTrue(kb.store.learnedWordList().none { it.word.equals("priay", ignoreCase = true) }, "gone from the list in Settings")
    }

    @Test
    fun aMistypedWordLearnedOnlyFromSlipsIsForgottenWhenFixedFromTheBar() {
        val kb = HabitsKeyboard()
        repeat(2) { kb.field().type("so seperatte ") }
        val user = kb.store.dictionaryNow("en")
        assertTrue(user.isLearnedWord("seperatte"))
        kb.field().type("so seperatte").pick("separate")
        assertFalse(user.isLearnedWord("seperatte"), "picked another word on the bar: forgotten")
    }

    @Test
    fun aWordAlsoUsedOnPurposeIsKeptWhenFixedOnce() {
        val kb = HabitsKeyboard()
        repeat(9) { kb.field().type("hi Priay ") }
        kb.field().type("hi Priay <<<<iya ")
        assertTrue(kb.store.dictionaryNow("en").isLearnedWord("priay"), "typed nine times without a fix: the user means it")
    }

    @Test
    fun withTheSettingOffNothingIsUnlearnedAsIn0110() {
        val kb = HabitsKeyboard(corrections = false)
        repeat(2) { kb.field().type("hi Priay ") }
        kb.field().type("hi Priay <<<<iya ")
        assertTrue(kb.store.dictionaryNow("en").isLearnedWord("priay"))
    }
}
