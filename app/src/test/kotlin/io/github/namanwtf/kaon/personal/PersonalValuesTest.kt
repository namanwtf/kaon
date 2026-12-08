package io.github.namanwtf.kaon.personal

import android.text.InputType
import io.github.namanwtf.kaon.personal.PersonalKind.ADDRESS
import io.github.namanwtf.kaon.personal.PersonalKind.EMAIL
import io.github.namanwtf.kaon.personal.PersonalKind.PHONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonalValuesTest {

    @Test
    fun emailAddressesAreKeptTrimmedAndOthersAreNot() {
        assertEquals("naman@example.com", PersonalValues.clean(EMAIL, "  naman@example.com "))
        assertEquals("first.last+tag@mail.example.co.in", PersonalValues.clean(EMAIL, "first.last+tag@mail.example.co.in"))
        for (bad in listOf("naman", "naman@", "@example.com", "naman@example", "na man@example.com", ".naman@example.com",
            "naman.@example.com", "na..man@example.com", "naman@-example.com", "naman@example.c", "a@b@example.com", "")) {
            assertNull(PersonalValues.clean(EMAIL, bad), bad)
        }
        assertNull(PersonalValues.clean(EMAIL, "a".repeat(65) + "@example.com"))
    }

    @Test
    fun phoneNumbersAreKeptWithTheirOwnSpacing() {
        assertEquals("+91 98765 43210", PersonalValues.clean(PHONE, "+91  98765 43210"))
        assertEquals("9876543210", PersonalValues.clean(PHONE, "9876543210"))
        assertEquals("(020) 7946-0958", PersonalValues.clean(PHONE, "(020) 7946-0958"))
        assertEquals("+1 555 0100 12", PersonalValues.clean(PHONE, "+1 555 0100 12"))
    }

    @Test
    fun shortCodesAndOddValuesAreNotPhoneNumbers() {
        for (otp in listOf("123456", "1234", "48213977")) assertNull(PersonalValues.clean(PHONE, otp), "a one-time code: $otp")
        assertNull(PersonalValues.clean(PHONE, "12-34")) // too few digits
        assertNull(PersonalValues.clean(PHONE, "98765+43210")) // a + in the middle
        assertNull(PersonalValues.clean(PHONE, "call 98765 43210"))
        assertNull(PersonalValues.clean(PHONE, "1234567890123456")) // more digits than any phone number
    }

    @Test
    fun aCardNumberTypedIntoAPhoneFieldIsRefused() {
        assertTrue(PersonalValues.luhn("4222222222222"))
        assertNull(PersonalValues.clean(PHONE, "4222222222222"))
        assertNull(PersonalValues.clean(PHONE, "4222 2222 22222"))
        // a number with its country code is a phone number even when its digits happen to pass the check
        assertTrue(PersonalValues.clean(PHONE, "+4222222222222") != null)
    }

    @Test
    fun aPhoneFieldRefusesShortCodesWhateverTheirSeparators() {
        for (code in listOf("1234 5678", "12-34-56-78", "123 456 78", "(12) 345-678", "+1234 5678")) {
            assertNull(PersonalValues.clean(PHONE, code), "8 digits or fewer: $code")
        }
        assertEquals("020 7946 0958", PersonalValues.clean(PHONE, "020 7946 0958"), "11 digits")
        // 9 digits without the country code are not a phone number anywhere Kaon is used (a bank routing number is 9 digits)
        assertNull(PersonalValues.clean(PHONE, "98765 4321"), "9 digits")
    }

    @Test
    fun aPhoneFieldRefusesNumbersThatAreNotShapedLikeAPhoneNumber() {
        assertNull(PersonalValues.clean(PHONE, "123-45-6789"), "a US social security number")
        assertNull(PersonalValues.clean(PHONE, "021000021"), "a bank routing number")
        assertNull(PersonalValues.clean(PHONE, "12345678901"), "an 11-digit account number")
        assertNull(PersonalValues.clean(PHONE, "1234567890"), "10 digits that start like no phone number")
        assertNull(PersonalValues.clean(PHONE, "5121234567"), "10 digits starting with 5 and not in the North American shape")
        assertNull(PersonalValues.clean(PHONE, "0012345678"), "two zeros: an international prefix, not a trunk prefix")
    }

    @Test
    fun phoneNumbersOfIndiaAndElsewhereAreStillLearned() {
        for (n in listOf(
            "98765 43210", "9876543210", "70123 45678", "6123456789", // mobiles in India: 10 digits from 6 to 9
            "098765 43210", "011 2345 6789", "080-2345-6789", "0124 234 5678", // with the trunk prefix 0
            "020 7946 0958", "(020) 7946-0958", // the United Kingdom, with the trunk prefix
            "(212) 555-0123", "415.555.2671", // North America
            "+91 98765 43210", "+1 212 555 0123", "+44 20 7946 0958", "+49 30 123456", // with the country code
        )) {
            assertEquals(n, PersonalValues.clean(PHONE, n), n)
        }
    }

    @Test
    fun aPhoneFieldRefusesTwelveDigitsOrMoreWithoutTheCountryCode() {
        for (id in listOf("123456789012", "50000123456789", "0091 98765 43210", "1234-5678-9012")) {
            assertNull(PersonalValues.clean(PHONE, id), "an ID or account number: $id")
        }
        assertEquals("+44 20 7946 0958", PersonalValues.clean(PHONE, "+44 20 7946 0958"))
        assertEquals("+919876543210", PersonalValues.clean(PHONE, "+919876543210"))
    }

    @Test
    fun aPhoneFieldRefusesAnythingCardShapedWhetherOrNotItPassesTheCardCheck() {
        for (card in listOf("4111 1111 1111 111", "4111-1111-1111-1112", "+4111 1111 1111 1111", "5500 0000 0000 0004")) {
            assertNull(PersonalValues.clean(PHONE, card), "card-shaped: $card")
        }
        assertFalse(PersonalValues.luhn("411111111111111"), "the first one fails the card check and is refused all the same")
    }

    @Test
    fun postalAddressesKeepTheirLinesAndNeedLetters() {
        assertEquals("12 MG Road\nBengaluru 560001", PersonalValues.clean(ADDRESS, " 12  MG Road \n\n Bengaluru 560001 "))
        assertNull(PersonalValues.clean(ADDRESS, "12"))
        assertNull(PersonalValues.clean(ADDRESS, "12345 678"))
        assertNull(PersonalValues.clean(ADDRESS, "a".repeat(201)))
    }

    @Test
    fun secretsAreNeverKeptInAnyKind() {
        // card numbers (Luhn), with or without spaces and dashes
        assertNull(PersonalValues.clean(ADDRESS, "Card 4111 1111 1111 1111"))
        assertNull(PersonalValues.clean(ADDRESS, "pay 4111-1111-1111-1111 now"))
        // an account number in the IBAN shape, whole or in groups of four
        assertNull(PersonalValues.clean(ADDRESS, "DE89370400440532013000"))
        assertNull(PersonalValues.clean(ADDRESS, "DE89 3704 0044 0532 0130 00"))
        assertNull(PersonalValues.clean(ADDRESS, "GB29 NWBK 6016 1331 9268 19"))
        // long runs of digits
        assertNull(PersonalValues.clean(ADDRESS, "Account 123456789012"))
        assertNull(PersonalValues.clean(EMAIL, "u123456789012@example.com"))
        // tokens: long runs of letters and digits mixed
        assertNull(PersonalValues.clean(EMAIL, "a1b2c3d4e5f6g7h8i9j0k@example.com"))
        assertNull(PersonalValues.clean(ADDRESS, "key sk3f8a9c0d1e2b4a5f6c7d8e9"))
    }

    @Test
    fun aCardNumberIsFoundWhateverComesBeforeOrAfterIt() {
        assertNull(PersonalValues.clean(ADDRESS, "John Smith 4111 1111 1111 1111 12/26"), "with its expiry date")
        assertNull(PersonalValues.clean(ADDRESS, "John Smith\n4111 1111 1111 1111 123"), "with its security code")
        assertNull(PersonalValues.clean(ADDRESS, "Card 4111.1111.1111.1111"), "with dots")
        assertNull(PersonalValues.clean(ADDRESS, "Card 3782 822463 10005"), "an American Express number")
        assertNull(PersonalValues.clean(ADDRESS, "No 7 4111 1111 1111 1111"), "with digits before it")
        assertNull(PersonalValues.clean(EMAIL, "4111-1111-1111-1111-99@example.com"))
    }

    @Test
    fun anIbanIsFoundAnywhereInTheValue() {
        assertNull(PersonalValues.clean(ADDRESS, "Acct DE89 3704 0044 0532 0130 00"))
        assertNull(PersonalValues.clean(ADDRESS, "Pay to GB29 NWBK 6016 1331 9268 19 today"))
        assertNull(PersonalValues.clean(ADDRESS, "Main St 5\nDE89370400440532013000\nBerlin"))
        assertTrue(PersonalValues.containsIban("iban de89 3704 0044 0532 0130 00"), "in any case")
        assertFalse(PersonalValues.containsIban("DE88 3704 0044 0532 0130 00"), "a wrong check digit is not an IBAN")
    }

    @Test
    fun aSocialSecurityNumberIsRefusedInAnyField() {
        assertNull(PersonalValues.clean(ADDRESS, "John Smith 123-45-6789"))
        assertNull(PersonalValues.clean(PHONE, "123-45-6789"))
    }

    @Test
    fun ordinaryValuesAreNotTakenForSecrets() {
        assertFalse(PersonalValues.looksSecret(ADDRESS, "House 12-3-456/7, Road No. 5\nBanjara Hills, Hyderabad 500034"))
        assertFalse(PersonalValues.looksSecret(ADDRESS, "4th Floor, DE12 Tower, Sector 62\nNoida 201301"))
        assertFalse(PersonalValues.looksSecret(ADDRESS, "221B Baker Street\nLondon NW1 6XE\n+44 20 7946 0958"))
        assertFalse(PersonalValues.looksSecret(ADDRESS, "Flat 4B, 221 Baker Street\nLondon NW1 6XE"))
        assertFalse(PersonalValues.looksSecret(ADDRESS, "Plot 12, Sector 45, Gurugram 122003"))
        assertFalse(PersonalValues.looksSecret(EMAIL, "naman.sharma2024@example.com"))
        assertFalse(PersonalValues.looksSecret(PHONE, "+91 98765 43210"))
        assertFalse(PersonalValues.looksSecret(PHONE, "9876543210"))
    }

    @Test
    fun theSameValueWrittenDifferentlyHasOneKey() {
        assertEquals(PersonalValues.key(EMAIL, "Naman@Example.com"), PersonalValues.key(EMAIL, "naman@example.com"))
        assertEquals(PersonalValues.key(PHONE, "+91 98765 43210"), PersonalValues.key(PHONE, "+91-98765-43210"))
        assertEquals("+919876543210", PersonalValues.key(PHONE, "+91 98765 43210"))
        assertEquals(PersonalValues.key(ADDRESS, "12 MG Road\nBengaluru"), PersonalValues.key(ADDRESS, "12 mg road  bengaluru."))
    }

    @Test
    fun masksHideMostOfTheValue() {
        assertEquals("n***@gmail.com", PersonalValues.mask(EMAIL, "naman@gmail.com"))
        assertEquals("+91 ••••• •3210", PersonalValues.mask(PHONE, "+91 98765 43210"))
        assertEquals("••••••3210", PersonalValues.mask(PHONE, "9876543210"))
        assertEquals("1• M• R••• B••••••••", PersonalValues.mask(ADDRESS, "12 MG Road\nBengaluru"))
        assertEquals("12 MG Road, Bengaluru", PersonalValues.oneLine("12 MG Road\nBengaluru"))
    }

    @Test
    fun fieldsAreRoutedByTheirInputType() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals(PersonalField.EMAIL, PersonalField.of(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertEquals(PersonalField.EMAIL, PersonalField.of(text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
        assertEquals(PersonalField.PHONE, PersonalField.of(InputType.TYPE_CLASS_PHONE))
        assertEquals(PersonalField.ADDRESS, PersonalField.of(text or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS))
        assertEquals(PersonalField.TEXT, PersonalField.of(text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertEquals(PersonalField.TEXT, PersonalField.of(text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE))
        for (none in listOf(
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_URI,
            text or InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
            text or InputType.TYPE_TEXT_VARIATION_FILTER,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_DATETIME,
            InputType.TYPE_NULL,
        )) assertEquals(PersonalField.NONE, PersonalField.of(none), "type $none")
        assertEquals(PersonalKind.EMAIL, PersonalField.EMAIL.kind)
        assertNull(PersonalField.TEXT.kind)
    }
}
