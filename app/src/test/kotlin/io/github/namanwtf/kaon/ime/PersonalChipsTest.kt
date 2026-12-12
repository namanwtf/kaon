package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.vault.FakeSealer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    /** The app (an autofill service, the system paste menu) puts [text] in the field: the keyboard only sees the cursor move. */
    private fun appPuts(ed: FakeTextEditor, text: String) {
        ed.commitText(text)
        val at = ed.caretPosition()
        logic.onSelectionUpdate(at, at, -1, -1)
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

    /** The keyboard is hidden in the field, another address is pasted there (Kaon is not told), the keyboard comes back. */
    @Test
    fun textReplacedWhileTheKeyboardWasHiddenIsNotLearned() {
        repeat(2) {
            val info = Any()
            open(email, visit = info)
            type("johnsmith@gmail.com")
            logic.finishInput() // hidden, in the same field
            open(email, FakeTextEditor("someone.else@corp.co"), visit = info) // shown again: the field holds the pasted address
            type("m") // completes the pasted value
            logic.onEnter()
            logic.finishInput()
        }
        // the address typed in full was counted when the keyboard was hidden (as leaving the field counts it); what was pasted
        // meanwhile, completed with one key, is not the user's typing
        assertEquals(listOf("johnsmith@gmail.com"), learned(PersonalKind.EMAIL), "never the pasted address")
    }

    @Test
    fun aValueTypedInTwoGoesAroundAHideIsStillLearned() {
        repeat(2) {
            val info = Any()
            val ed = open(email, visit = info)
            type("naman@exam")
            logic.finishInput() // hidden in the same field, nothing changes meanwhile
            open(email, ed, visit = info)
            type("ple.com")
            logic.onEnter()
            logic.finishInput()
        }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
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
    fun inAMessageAnEmailAddressIsNeverLearned() {
        repeat(3) { fill(message, "Mail me at naman@example.com ok") }
        repeat(3) { fill(message, "naman@example.com") }
        assertEquals(0, store.count(), "only an email field learns an email address")
    }

    @Test
    fun aPhoneNumberOrAddressInAnEmailFieldIsNotLearnedEither() {
        repeat(3) { fill(email, "+91 98765 43210") }
        repeat(3) { fill(phone, "naman@example.com") }
        assertEquals(0, store.count())
    }

    @Test
    fun pastedWithTheClipboardChipIsNotLearned() {
        repeat(3) {
            open(email)
            logic.pasteText("naman@example.com")
            logic.finishInput()
        }
        repeat(3) {
            open(email)
            type("n")
            logic.pasteText("aman@example.com")
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    @Test
    fun pastedFromTheMenuOrAutofilledAfterOneKeyIsNotLearned() {
        repeat(3) {
            val ed = open(phone)
            type("9")
            appPuts(ed, "876543210") // the app puts in the rest: an autofill service, or the paste menu
            logic.finishInput()
        }
        repeat(3) {
            val ed = open(email)
            appPuts(ed, "naman@example.com")
            type("x")
            logic.onDelete(0)
            logic.finishInput()
        }
        assertEquals(0, store.count())
    }

    @Test
    fun aValueWhoseEndCameFromElsewhereIsNotLearnedEvenWhenMostWasTyped() {
        repeat(3) {
            val ed = open(email)
            type("naman@exa")
            appPuts(ed, "mple.com")
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.EMAIL))
    }

    /** Deletes everything before the cursor with the delete key. */
    private fun deleteAll(ed: FakeTextEditor) {
        while (ed.caretPosition() > 0) logic.onDelete(0)
    }

    @Test
    fun typedThenDeletedThenPastedFromTheMenuIsNotLearned() {
        repeat(3) {
            val ed = open(phone)
            type("9876543210")
            deleteAll(ed)
            appPuts(ed, "9123456780") // the system paste menu
            logic.finishInput()
        }
        assertEquals(0, store.count())
    }

    @Test
    fun anotherAccountPickedFromAnAutofillDropdownAfterTypingIsNotLearned() {
        repeat(3) {
            val ed = open(email)
            type("naman@example.com")
            ed.select(0, ed.caretPosition())
            appPuts(ed, "nikhil@example.com") // the other account picked in the autofill dropdown replaces what was typed
            logic.finishInput()
        }
        assertEquals(0, store.count())
    }

    @Test
    fun aFriendsNumberStartedThenPastedIsNotLearned() {
        repeat(3) {
            val ed = open(phone)
            type("+91 98765 4")
            repeat(7) { logic.onDelete(0) }
            appPuts(ed, "91234 56780")
            logic.finishInput()
        }
        assertEquals(0, store.count())
    }

    @Test
    fun aValueTypedEntirelyOnTheKeysIsStillLearnedAndSeparatorsTheAppAddsDoNotCount() {
        repeat(2) { fill(email, "naman@example.com") }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
        repeat(2) {
            val ed = open(phone)
            type("9876543210")
            // the app formats the number as it is typed: separators only
            ed.select(0, ed.caretPosition())
            appPuts(ed, "98765 43210")
            logic.finishInput()
        }
        assertEquals(listOf("98765 43210"), learned(PersonalKind.PHONE))
    }

    @Test
    fun aSameLengthChangeByTheAppWithTheCursorLeftWhereItWasIsNotLearned() {
        repeat(2) {
            val ed = open(phone)
            type("9876543210")
            // the app (or an autofill service) swaps the number for another of the same length: the field reports the
            // cursor at 10, as after Kaon's own last key, so the report alone looks like Kaon's own echo
            ed.select(0, ed.caretPosition())
            ed.commitText("9123456780")
            logic.onSelectionUpdate(10, 10, -1, -1)
            logic.onEnter() // Next
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.PHONE))
    }

    @Test
    fun aCountryCodeTheAppPutsInFrontOfTheTypedDigitsIsFormatting() {
        repeat(2) {
            val ed = open(phone)
            type("9")
            ed.select(0, ed.caretPosition())
            appPuts(ed, "+91 9") // the app adds the country code once typing starts
            type("876543210")
            logic.finishInput()
        }
        val got = learned(PersonalKind.PHONE)
        assertEquals(1, got.size, got.toString())
        assertEquals("919876543210", got.single().filter { it.isDigit() })
    }

    @Test
    fun aDifferentNumberBehindACountryCodeIsStillNotLearned() {
        repeat(2) {
            val ed = open(phone)
            type("9876543210")
            ed.select(0, ed.caretPosition())
            appPuts(ed, "+91 9123456780")
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.PHONE))
    }

    @Test
    fun typedCharactersThatWereDeletedDoNotCount() {
        repeat(3) {
            val ed = open(address)
            type("12 Main Street Pune")
            deleteAll(ed)
            type("12")
            // Kaon's own insertion, so not text from elsewhere, but not typed on the keys either
            assertTrue(logic.insertDictation("Main Street Pune 411001"))
            assertTrue("411001" in ed.dump(), ed.dump())
            logic.finishInput()
        }
        assertEquals(0, store.count(), "2 typed characters still there out of 22")
    }

    @Test
    fun eachValueCountsOncePerVisitEvenWithAnotherInBetween() {
        val ed = open(email)
        for (v in listOf("naman@example.com", "work@example.org", "naman@example.com")) {
            type(v)
            logic.onEnter()
            ed.select(0, ed.dump().length - 1)
            logic.onDelete(0)
        }
        logic.finishInput()
        assertEquals(emptyList(), learned(PersonalKind.EMAIL), "one visit: each value once")
        fill(email, "naman@example.com")
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
    }

    @Test
    fun searchFieldsNeitherLearnNorOffer() {
        val searchEmail = profile(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_SEARCH)
        val goPhone = profile(InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_GO)
        repeat(3) {
            fill(searchEmail, "naman@example.com")
            fill(goPhone, "+91 98765 43210")
        }
        assertEquals(0, store.count())
        repeat(2) { fill(email, "naman@example.com") }
        open(searchEmail)
        assertEquals(emptyList(), chipTexts())
        open(profile(text, EditorInfo.IME_ACTION_SEARCH))
        type("naman@")
        assertEquals(emptyList(), chipTexts(), "nor after an @ in a search box")
    }

    @Test
    fun whileThePhoneIsLockedNothingIsLearnedOrOffered() {
        var locked = true
        chips.locked = { locked }
        repeat(3) { fill(email, "naman@example.com") }
        assertEquals(0, store.count())
        locked = false
        repeat(2) { fill(email, "naman@example.com") }
        locked = true
        open(email)
        assertEquals(emptyList(), chipTexts())
        open(message)
        type("naman@")
        assertEquals(emptyList(), chipTexts())
        locked = false
        open(email)
        assertEquals(listOf("naman@example.com"), chipTexts())
    }

    @Test
    fun thePhoneLockingWhileTheFieldIsOpenHidesTheChips() {
        repeat(2) { fill(email, "naman@example.com") }
        var locked = false
        var now = 0L
        chips.locked = { locked }
        chips.clock = { now }
        open(email)
        assertEquals(listOf("naman@example.com"), chipTexts())
        locked = true
        now += PersonalChips.LOCK_RECHECK_MS
        type("n")
        assertEquals(emptyList(), chipTexts(), "locked since the field started")
    }

    @Test
    fun theLockIsNotAskedOnEveryKey() {
        repeat(2) { fill(email, "naman@example.com") }
        var asked = 0
        chips.locked = { asked++; false }
        chips.clock = { 0L }
        open(email)
        val atStart = asked
        type("naman@exam")
        assertEquals(atStart, asked, "within a second: not asked again")
    }

    @Test
    fun holdingAChipForgetsTheValue() {
        repeat(2) { fill(email, "naman@example.com") }
        repeat(2) { fill(email, "work@example.org") }
        open(email)
        val index = chipTexts().indexOf("work@example.org")
        assertEquals("work@example.org", logic.onCandidateLongPress(index))
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
        assertEquals(listOf("naman@example.com"), chipTexts())
        scheduler.runAll()
        open(email)
        assertEquals(listOf("naman@example.com"), chipTexts())
    }

    @Test
    fun aPickedChipCountsAsAUse() {
        repeat(2) { fill(email, "naman@example.com") }
        val before = store.all().single().uses
        open(email)
        logic.onCandidate(0)
        logic.finishInput()
        assertEquals(before + 1, store.all().single().uses)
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

    // ---- what is kept: only the final value at leave or action, seen twice (three times for a likely typo) ----

    @Test
    fun onlyTheFinalValueAtLeavingCountsNotWhatWasTypedOnTheWay() {
        repeat(2) {
            open(email)
            type("naman@gmial.com")
            repeat(8) { logic.onDelete(0) } // back to "naman@g"
            type("mail.com")
            logic.finishInput()
        }
        assertEquals(listOf("naman@gmail.com"), learned(PersonalKind.EMAIL))
        store.saveNow()
        assertTrue(store.all().none { "gmial" in it.value }, "the typo on the way was never counted")
    }

    @Test
    fun onlyTheFinalValueAtTheActionCounts() {
        repeat(2) {
            open(email)
            type("naman@exmaple.com")
            repeat(11) { logic.onDelete(0) }
            type("example.com")
            logic.onEnter()
            logic.finishInput()
        }
        assertEquals(listOf("naman@example.com"), learned(PersonalKind.EMAIL))
    }

    @Test
    fun aOneOffTypoIsNeverWritten() {
        val dir = PredictionTestSupport.tempDir()
        val sealer = FakeSealer()
        val s = PersonalDetailsStore(dir, sealer, ManualScheduler(), 30_000L) { 20_000L }
        s.loaded()
        repeat(2) { s.observe(PersonalKind.EMAIL, "naman@gmail.com") }
        s.observe(PersonalKind.EMAIL, "naman@gmial.com")
        s.observe(PersonalKind.PHONE, "+91 98765 43210")
        s.saveNow()
        val again = PersonalDetailsStore(dir, sealer, ManualScheduler(), 30_000L) { 20_000L }
        assertEquals(listOf("naman@gmail.com"), again.all().map { it.value }, "seen once: never on the disk")
    }

    @Test
    fun aLikelyTypoOfALearnedAddressIsKeptOnlyTheThirdTimeAndOfferedBelowIt() {
        repeat(2) { fill(email, "naman@gmail.com") }
        repeat(2) { fill(email, "naman@gmial.com") }
        assertEquals(listOf("naman@gmail.com"), learned(PersonalKind.EMAIL), "a typo made twice is not kept")
        fill(email, "naman@gmial.com")
        assertEquals(setOf("naman@gmail.com", "naman@gmial.com"), learned(PersonalKind.EMAIL).toSet())
        open(email)
        type("nam")
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), chipTexts(), "never above the established value")
        logic.finishInput()
    }

    @Test
    fun aTranslationWrittenIntoTheFieldIsNeverLearnedAsTheUsersOwnAddress() {
        // the translation bar is not offered in an address field (TranslateBar.allowedIn); were the text replaced there anyway,
        // the visit counts as text from elsewhere
        repeat(2) {
            open(address)
            type("12 MG Road")
            val source = logic.fieldText(2000)!!
            assertTrue(logic.replaceWithTranslation(source, "12 MG Road Bengaluru 560001"))
            logic.finishInput()
        }
        assertEquals(emptyList(), learned(PersonalKind.ADDRESS))
        // the same typed by hand, twice, is learned as before
        repeat(2) { fill(address, "12 MG Road Bengaluru 560001") }
        assertEquals(listOf("12 MG Road Bengaluru 560001"), learned(PersonalKind.ADDRESS))
    }

    @Test
    fun aReplaceThatDidNotHappenLeavesTheUsersOwnTypingAsItWas() {
        // the field no longer holds what was translated: nothing is written, and the visit is still the user's own typing
        repeat(2) {
            open(address)
            type("12 MG Road Bengaluru 560001")
            val stale = InputLogic.FieldText("12 MG Road", selection = false, before = 10, after = 0)
            assertFalse(logic.replaceWithTranslation(stale, "something else"))
            logic.finishInput()
        }
        assertEquals(listOf("12 MG Road Bengaluru 560001"), learned(PersonalKind.ADDRESS))
    }
}
