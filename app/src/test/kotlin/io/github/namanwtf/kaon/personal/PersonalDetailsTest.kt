package io.github.namanwtf.kaon.personal

import io.github.namanwtf.kaon.personal.PersonalKind.ADDRESS
import io.github.namanwtf.kaon.personal.PersonalKind.EMAIL
import io.github.namanwtf.kaon.personal.PersonalKind.PHONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonalDetailsTest {
    private var day = 20_000L
    private val details = PersonalDetails(clock = { day })

    private fun learn(kind: PersonalKind, value: String, times: Int = 2) = repeat(times) { details.observe(kind, value) }

    @Test
    fun aValueIsLearnedOnlyTheSecondTimeAndSeenOnceStaysInMemoryOnly() {
        assertFalse(details.observe(EMAIL, "naman@example.com"))
        assertEquals(0, details.size)
        assertFalse("naman" in String(details.serialize()), "seen once: never in what is written")
        assertTrue(details.observe(EMAIL, "Naman@Example.com"))
        assertEquals(1, details.size)
        assertTrue(details.contains(EMAIL, "naman@example.com"))
        assertEquals("Naman@Example.com", details.all().single().value, "the spelling used last")
        assertTrue(details.observe(EMAIL, "naman@example.com"), "a use of a learned value is a change to save")
    }

    @Test
    fun invalidAndSecretValuesAreNeverCounted() {
        learn(PHONE, "123456", times = 5)
        learn(PHONE, "4222222222222", times = 5)
        learn(EMAIL, "not an email", times = 5)
        learn(ADDRESS, "Card 4111 1111 1111 1111", times = 5)
        assertEquals(0, details.size)
    }

    @Test
    fun kindsAreSeparate() {
        learn(EMAIL, "naman@example.com")
        assertTrue(details.offers(PHONE, "", 5).isEmpty())
        assertEquals(listOf("naman@example.com"), details.offers(EMAIL, "", 5))
    }

    @Test
    fun offersCompleteWhatIsTypedButNotAnExactMatch() {
        learn(EMAIL, "naman@example.com")
        learn(EMAIL, "nina@example.org")
        assertEquals(listOf("naman@example.com"), details.offers(EMAIL, "NAM", 5))
        assertEquals(2, details.offers(EMAIL, "n", 5).size)
        assertTrue(details.offers(EMAIL, "naman@example.com", 5).isEmpty())
        assertTrue(details.offers(EMAIL, "x", 5).isEmpty())
        assertEquals(1, details.offers(EMAIL, "", 1).size)
    }

    @Test
    fun aPhoneNumberIsFoundByItsDigitsWithOrWithoutTheCountryCode() {
        learn(PHONE, "+91 98765 43210")
        assertEquals(listOf("+91 98765 43210"), details.offers(PHONE, "98765", 2))
        assertEquals(listOf("+91 98765 43210"), details.offers(PHONE, "+91 987", 2))
        assertEquals(listOf("+91 98765 43210"), details.offers(PHONE, "+9198", 2))
        assertTrue(details.offers(PHONE, "+44", 2).isEmpty())
        assertTrue(details.offers(PHONE, "+", 2).isEmpty(), "a lone + says nothing yet")
    }

    @Test
    fun addressesMatchIgnoringCaseAndSpacing() {
        learn(ADDRESS, "12 MG Road\nBengaluru 560001")
        assertEquals(listOf("12 MG Road\nBengaluru 560001"), details.offers(ADDRESS, "12 mg  road", 1))
    }

    @Test
    fun rankingIsByUseThenRecency() {
        learn(EMAIL, "work@example.com", times = 2)
        learn(EMAIL, "home@example.com", times = 5)
        assertEquals(listOf("home@example.com", "work@example.com"), details.offers(EMAIL, "", 2))
        // used more since: it comes first
        day += 1
        learn(EMAIL, "new@example.com", times = 6)
        assertEquals(listOf("new@example.com", "home@example.com"), details.offers(EMAIL, "", 2))
    }

    @Test
    fun weightDecaysWithAHalfLifeSoOldValuesFallBehindAndAreForgotten() {
        learn(EMAIL, "old@example.com", times = 4) // weight 2 + 2 uses
        day += 240 // two half-lives: weight 4 -> 1
        learn(EMAIL, "new@example.com", times = 2)
        assertEquals(listOf("new@example.com", "old@example.com"), details.offers(EMAIL, "", 2))
        val w = details.all().first { it.value == "old@example.com" }.weight
        assertEquals(1f, w, 0.01f)
        day += 600 // far below the smallest weight kept
        details.serialize()
        assertFalse(details.contains(EMAIL, "old@example.com"))
    }

    @Test
    fun aUseAddsOneToTheDecayedWeight() {
        learn(EMAIL, "naman@example.com") // weight 2
        day += 120 // 1
        details.observe(EMAIL, "naman@example.com")
        val d = details.all().single()
        assertEquals(2f, d.weight, 0.01f)
        assertEquals(3, d.uses)
        assertEquals(day, d.lastDay)
    }

    @Test
    fun aValueSeenOnceLongAgoDoesNotCountTowardsTheSecondTime() {
        details.observe(EMAIL, "naman@example.com")
        day += 200
        assertFalse(details.observe(EMAIL, "naman@example.com"))
        assertEquals(0, details.size)
        assertTrue(details.observe(EMAIL, "naman@example.com"))
    }

    @Test
    fun atMostTheConfiguredNumberOfEachKindTheWeakestGo() {
        val small = PersonalDetails(PersonalDetails.Config(maxPerKind = 3), clock = { day })
        repeat(3) { i -> repeat(3) { small.observe(EMAIL, "user$i@example.com") } }
        repeat(2) { small.observe(EMAIL, "weak@example.com") }
        repeat(2) { small.observe(PHONE, "+91 98765 43210") }
        assertEquals(4, small.size)
        assertFalse(small.contains(EMAIL, "weak@example.com"))
        assertTrue(small.contains(PHONE, "+91 98765 43210"))
    }

    @Test
    fun valuesSeenOnceAreCapped() {
        val small = PersonalDetails(PersonalDetails.Config(maxPending = 5), clock = { day })
        repeat(50) { small.observe(EMAIL, "user$it@example.com") }
        // only the last few can still become learned with one more sighting
        repeat(50) { small.observe(EMAIL, "user$it@example.com") }
        assertTrue(small.size <= 6, "learned ${small.size}")
    }

    @Test
    fun forgetAndClearAndDropPending() {
        learn(EMAIL, "naman@example.com")
        details.observe(PHONE, "+91 98765 43210")
        assertTrue(details.forget(EMAIL, "NAMAN@example.com"))
        assertFalse(details.forget(EMAIL, "naman@example.com"))
        details.dropPending()
        assertFalse(details.observe(PHONE, "+91 98765 43210"), "the once-seen value was forgotten: this is its first time again")
        learn(ADDRESS, "12 MG Road, Bengaluru")
        details.clear()
        assertEquals(0, details.size)
        assertFalse(details.observe(PHONE, "+91 98765 43210"))
    }

    @Test
    fun serializeAndLoadRoundTripWithLineBreaks() {
        learn(EMAIL, "naman@example.com")
        learn(PHONE, "+91 98765 43210", times = 3)
        learn(ADDRESS, "12 MG Road\nBengaluru 560001")
        val bytes = details.serialize()
        val again = PersonalDetails(clock = { day })
        again.load(bytes)
        assertEquals(details.all(), again.all())
        assertTrue(String(bytes).startsWith("KAON-PERSONAL 1\n"))
    }

    @Test
    fun aFileWithAnotherHeaderIsRejectedAndChangesNothing() {
        learn(EMAIL, "naman@example.com")
        assertFailsWith<IllegalArgumentException> { details.load("KAON-USERDICT 1\nzorblax".toByteArray()) }
        assertFailsWith<IllegalArgumentException> { details.load(ByteArray(0)) }
        assertEquals(1, details.size)
    }

    @Test
    fun badLinesAndSecretsInAFileAreSkipped() {
        val text = "KAON-PERSONAL 1\n" +
            "E\t2.000\t20000\t2\tnaman@example.com\n" +
            "E\t2.000\t20000\t2\tu123456789012@example.com\n" +
            "P\tNaN\t20000\t2\t+91 98765 43210\n" +
            "X\t2.000\t20000\t2\tsomething\n" +
            "garbage\n" +
            "A\t9999\t99999999\t-3\t12 MG Road\\nBengaluru\n"
        details.load(text.toByteArray())
        assertEquals(listOf("naman@example.com", "12 MG Road\nBengaluru"), details.all().map { it.value })
        val a = details.all().first { it.kind == ADDRESS }
        assertEquals(64f, a.weight, 0.01f)
        assertEquals(day, a.lastDay)
        assertEquals(0, a.uses)
    }

    // ---- a likely typo of a learned value (one or two character edits from it) ----

    @Test
    fun aNearCopyOfALearnedEmailIsKeptOnlyAfterThreeSightings() {
        learn(EMAIL, "naman@gmail.com")
        assertFalse(details.observe(EMAIL, "naman@gmial.com"))
        assertFalse(details.observe(EMAIL, "naman@gmial.com"), "twice is not enough for a likely typo")
        assertFalse(details.contains(EMAIL, "naman@gmial.com"))
        assertFalse("gmial" in String(details.serialize()), "never written while not kept")
        assertTrue(details.observe(EMAIL, "naman@gmial.com"), "the third time it is kept")
        assertTrue(details.contains(EMAIL, "naman@gmial.com"))
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com").sorted(), details.all().map { it.value }.sorted(), "the established value is not changed or merged")
    }

    @Test
    fun aPhoneNumberOneDigitOffNeedsThreeSightingsAndAnUnrelatedValueStillTwo() {
        learn(PHONE, "+91 98765 43210")
        learn(PHONE, "+91 98765 43211")
        assertFalse(details.contains(PHONE, "+91 98765 43211"), "one digit off")
        learn(EMAIL, "naman@gmail.com")
        learn(EMAIL, "work@example.org")
        assertTrue(details.contains(EMAIL, "work@example.org"), "not near any learned value: twice is enough")
        learn(PHONE, "+44 20 7946 0958")
        assertTrue(details.contains(PHONE, "+44 20 7946 0958"))
    }

    @Test
    fun aNearCopyIsNeverOfferedAboveANearValueUsedMore() {
        learn(EMAIL, "naman@gmail.com")
        learn(EMAIL, "naman@gmial.com", times = 3)
        // kept the third time, its extra sighting no use: level with the established value, which was learned first
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), details.offers(EMAIL, "", 3))
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), details.offers(EMAIL, "nam", 3))
        assertEquals(listOf("naman@gmail.com"), details.offers(EMAIL, "nam", 1), "one slot: the established value")
        // the order is kept by the file, and when the file is read after something was learned meanwhile
        val again = PersonalDetails(clock = { day })
        again.load(details.serialize())
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), again.offers(EMAIL, "", 3))
        val late = PersonalDetails(clock = { day })
        repeat(2) { late.observe(EMAIL, "naman@gmial.com") }
        late.absorb(again)
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), late.offers(EMAIL, "", 3))
    }

    @Test
    fun theRealValueIsNotPinnedBelowAnEarlierTypo() {
        // the typo learned first (twice, as 0.1.10 kept it), the real address used three times as often since
        repeat(2) { details.observe(EMAIL, "naman@gmial.com") }
        repeat(6) { details.observe(EMAIL, "naman@gmail.com") }
        assertEquals(listOf("naman@gmail.com", "naman@gmial.com"), details.offers(EMAIL, "nam", 3), "used more: first")
        // the same from a file written by 0.1.10, where the typo comes first
        val old = PersonalDetails(clock = { day })
        old.load("KAON-PERSONAL 1\nE\t2.000\t$day\t2\tnaman@gmial.com\nE\t6.000\t$day\t6\tnaman@gmail.com\n".toByteArray())
        assertEquals("naman@gmail.com", old.offers(EMAIL, "nam", 3).first())
        // and a value the user really uses more is not held down by an older near one
        repeat(8) { details.observe(EMAIL, "naman@gmial.com") }
        assertEquals("naman@gmial.com", details.offers(EMAIL, "nam", 3).first(), "used more often now: the user's")
    }

    @Test
    fun theNearCheckIsWorkedOutOnceForTheSameValues() {
        learn(EMAIL, "naman@gmail.com")
        learn(EMAIL, "naman@gmial.com", times = 3)
        learn(EMAIL, "work@example.org")
        details.offers(EMAIL, "", 3)
        val first = details.nearComputed
        assertTrue(first > 0)
        repeat(20) { details.offers(EMAIL, "", 3) }
        assertEquals(first, details.nearComputed, "the same learned values: nothing worked out again at each key")
        details.forget(EMAIL, "work@example.org")
        details.offers(EMAIL, "", 3)
        assertTrue(details.nearComputed > first, "a value forgotten empties it")
    }

    @Test
    fun valuesThatAreNotNearCopiesKeepTheirRanking() {
        learn(EMAIL, "naman@gmail.com")
        learn(EMAIL, "work@example.org", times = 5)
        assertEquals(listOf("work@example.org", "naman@gmail.com"), details.offers(EMAIL, "", 3))
    }

    @Test
    fun nearMeansOneOrTwoEdits() {
        assertTrue(PersonalDetails.near("naman@gmail.com", "naman@gmial.com"), "a swap is one edit")
        assertTrue(PersonalDetails.near("+919876543210", "+919876543211"))
        assertTrue(PersonalDetails.near("naman@gmail.com", "nman@gmail.co"))
        assertFalse(PersonalDetails.near("naman@gmail.com", "naman@gmail.com"), "the same value")
        assertFalse(PersonalDetails.near("naman@gmail.com", "work@example.org"))
        assertFalse(PersonalDetails.near("+919876543210", "+919876500000"))
    }
}
