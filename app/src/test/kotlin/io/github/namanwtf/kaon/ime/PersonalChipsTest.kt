package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.vault.FakeSealer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Learned email addresses, phone numbers and addresses through [InputLogic], as the keyboard drives it. */
class PersonalChipsTest {
    private class FakeProvider : SuggestionProvider {
        val committed = ArrayList<String>()
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word
        }
    }

    private class Recorder : InputLogic.Listener {
        var suggestions: List<Candidate> = emptyList()
        override fun onSuggestions(candidates: List<Candidate>) { suggestions = candidates }
        override fun onAutoShift(shift: AutoShift) = Unit
    }

    private val scheduler = ManualScheduler()
    private val store = PersonalDetailsStore(PredictionTestSupport.tempDir(), FakeSealer(), scheduler, 30_000L) { 20_000L }
    private val chips = PersonalChips(store)
    private val provider = FakeProvider()
    private val recorder = Recorder()
    private val logic = InputLogic(provider, recorder) { 10_000L }.also { it.personal = chips }

    private val text = InputType.TYPE_CLASS_TEXT
    private val email = profile(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
    private val phone = profile(InputType.TYPE_CLASS_PHONE)
    private val address = profile(
        text or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
        EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION, // Enter starts a new line
    )
    private val message = profile(text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

    private fun profile(inputType: Int, imeOptions: Int = EditorInfo.IME_ACTION_NEXT) =
        InputProfile.from(inputType, imeOptions, null, 0)

    /** A new field is focused ([visit] is its EditorInfo: a new one per field). */
    private fun open(p: InputProfile, ed: FakeTextEditor = FakeTextEditor(), visit: Any = Any()): FakeTextEditor {
        chips.nextVisit = visit
        logic.startInput(ed, p)
        scheduler.runAll() // the store is read in the background
        return ed
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
    }

    /** Types [value] into a new field of [p] and leaves it. */
    private fun fill(p: InputProfile, value: String, visit: Any = Any()) {
        open(p, visit = visit)
        type(value)
        logic.finishInput()
    }

    private fun learned(kind: PersonalKind) = store.all().filter { it.kind == kind }.map { it.value }

    private fun chipTexts() = recorder.suggestions.filter { it.kind == CandidateKind.PERSONAL }.map { it.text }

    @Test
    fun anEmailAddressIsLearnedTheSecondTimeItIsTyped() {
        fill(email, "naman@example.com")
        assertEquals(emptyList(), learned(PersonalKind.EMAIL), "once: in memory only")
        fill(email, "naman@example.com")
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
    }

    @Test
    fun anEmptyEmailFieldOffersTheLearnedAddressesAndATapFillsIt() {
        repeat(2) { fill(email, "naman@example.com") }
        repeat(2) { fill(email, "work@example.org") }
        val ed = open(email)
        assertEquals(2, chipTexts().size)
        assertTrue(recorder.suggestions.all { it.kind == CandidateKind.PERSONAL })
        type("wo")
        assertEquals(listOf("work@example.org"), chipTexts())
        logic.onCandidate(0)
        assertEquals("work@example.org|", ed.dump())
        assertEquals(emptyList(), chipTexts(), "complete: nothing more to offer")
        type("x")
        assertEquals(emptyList(), chipTexts())
    }

    @Test
    fun theKeyboardHiddenAndShownAgainInTheSameFieldCountsOnce() {
        val info = Any()
        fill(email, "naman@example.com", visit = info)
        open(email, FakeTextEditor("naman@example.com"), visit = info)
        type("x")
        logic.onDelete(0)
        logic.finishInput()
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    @Test
    fun enterThenLeavingTheFieldCountsOnce() {
        open(email)
        type("naman@example.com")
        logic.onEnter()
        logic.finishInput()
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    @Test
    fun enterCommitsTheValue() {
        repeat(2) {
            open(email)
            type("naman@example.com")
            logic.onEnter()
        }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
    }

    @Test
    fun aValueFilledInByAnotherAppAndNotEditedIsNotLearned() {
        repeat(3) {
            open(email, FakeTextEditor("autofilled@example.com"))
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    @Test
    fun phoneNumbersInPhoneFieldsMatchedByTheirDigits() {
        repeat(2) { fill(phone, "+91 98765 43210") }
        assertEquals(listOf("+91 98765 43210"), learned(PersonalKind.PHONE))
        val ed = open(phone)
        assertEquals(listOf("+91 98765 43210"), chipTexts())
        type("987")
        assertEquals(listOf("+91 98765 43210"), chipTexts())
        logic.onCandidate(0)
        assertEquals("+91 98765 43210|", ed.dump())
        open(email)
        assertEquals(emptyList(), chipTexts(), "a phone number is never offered in an email field")
    }

    @Test
    fun addressesInAddressFieldsAsOneChipOnOneLine() {
        repeat(2) {
            open(address)
            type("12 MG Road")
            logic.onEnter()
            type("Bengaluru 560001")
            logic.finishInput()
        }
        assertEquals(listOf("12 MG Road\nBengaluru 560001"), learned(PersonalKind.ADDRESS))
        val ed = open(address)
        assertEquals(listOf("12 MG Road, Bengaluru 560001"), chipTexts())
        type("12 m")
        assertEquals(1, chipTexts().size)
        logic.onCandidate(0)
        assertEquals("12 MG Road\nBengaluru 560001|", ed.dump())
    }

    @Test
    fun inAMessageAnEmailAddressIsLearnedWhenASpaceEndsIt() {
        repeat(2) { fill(message, "Mail me at naman@example.com ok") }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
        assertEquals(emptyList(), learned(PersonalKind.PHONE))
    }

    @Test
    fun inAMessageALearnedAddressIsOfferedOnlyAfterTheAt() {
        repeat(2) { fill(email, "naman@example.com") }
        val ed = open(message)
        assertEquals(emptyList(), chipTexts(), "an empty message offers no address")
        type("Write to nam")
        assertEquals(emptyList(), chipTexts(), "not from the first letters of a word")
        type("an@")
        assertEquals(listOf("naman@example.com"), chipTexts())
        assertEquals(1, recorder.suggestions.size, "the one chip on the strip")
        logic.onCandidate(0)
        assertEquals("Write to naman@example.com|", ed.dump())
        type(" ")
        assertEquals(emptyList(), chipTexts())
    }

    @Test
    fun aMessageAtWithNothingBeforeItOffersNothing() {
        repeat(2) { fill(email, "naman@example.com") }
        open(message)
        type("@")
        assertEquals(emptyList(), chipTexts())
    }

    @Test
    fun neverInPasswordFields() {
        val password = profile(text or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val webPassword = profile(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        val pin = profile(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        repeat(3) {
            fill(password, "naman@example.com ")
            fill(webPassword, "naman@example.com ")
            fill(pin, "9876543210")
        }
        assertEquals(0, store.count())
        repeat(2) { fill(email, "naman@example.com") }
        open(password)
        type("n")
        assertEquals(emptyList(), chipTexts())
    }

    @Test
    fun neverInFieldsThatAskForNoPersonalisedLearning() {
        val private = profile(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        repeat(3) { fill(private, "naman@example.com") }
        assertEquals(0, store.count())
        repeat(2) { fill(email, "naman@example.com") }
        open(private)
        assertEquals(emptyList(), chipTexts(), "nor offered there")
    }

    @Test
    fun neverWhileNeverLearnIsOn() {
        repeat(2) { fill(email, "naman@example.com") }
        logic.config.incognitoForce = true
        repeat(3) { fill(email, "other@example.com") }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
        open(email)
        assertEquals(emptyList(), chipTexts(), "nor offered")
    }

    @Test
    fun switchingOnNeverLearnInsideTheFieldCountsAtOnce() {
        fill(email, "other@example.com")
        open(email)
        type("other@example.com")
        logic.config.incognitoForce = true
        logic.finishInput()
        logic.config.incognitoForce = false
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    @Test
    fun neverInFieldsThatAskForNoSuggestions() {
        val plain = profile(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        repeat(3) { fill(plain, "naman@example.com ") }
        assertEquals(0, store.count())
    }

    @Test
    fun nothingInFieldsOfOtherKinds() {
        val uri = profile(text or InputType.TYPE_TEXT_VARIATION_URI)
        val number = profile(InputType.TYPE_CLASS_NUMBER)
        repeat(3) {
            fill(uri, "naman@example.com ")
            fill(number, "9876543210")
        }
        assertEquals(0, store.count())
    }

    @Test
    fun switchedOffNothingIsLearnedOrOfferedAndWhatWasSeenOnceIsDropped() {
        repeat(2) { fill(email, "naman@example.com") }
        fill(email, "once@example.com")
        chips.enabled = false
        fill(email, "once@example.com")
        repeat(3) { fill(email, "off@example.com") }
        open(email)
        assertEquals(emptyList(), chipTexts())
        chips.enabled = true
        fill(email, "once@example.com")
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL), "nothing learned meanwhile; once@ starts again")
        open(email)
        assertEquals(listOf("naman@example.com"), chipTexts())
    }

    @Test
    fun secretsTypedIntoTheseFieldsAreNeverLearned() {
        repeat(3) {
            fill(phone, "123456") // a one-time code
            fill(phone, "4222222222222") // a card number
            fill(address, "4111 1111 1111 1111")
            fill(message, "key a1b2c3d4e5f6g7h8i9j0@example.com ")
        }
        assertEquals(0, store.count())
    }

    @Test
    fun withSuggestionsOffTheStripStaysEmpty() {
        repeat(2) { fill(email, "naman@example.com") }
        logic.config.suggestions = false
        open(email)
        assertEquals(emptyList(), chipTexts())
    }

    @Test
    fun aChipIsNeverShownToTheWordProvider() {
        repeat(2) { fill(email, "naman@example.com") }
        provider.committed.clear()
        open(message)
        type("to naman@")
        logic.onCandidate(0)
        assertTrue(provider.committed.none { '@' in it }, "${provider.committed}")
    }
}
