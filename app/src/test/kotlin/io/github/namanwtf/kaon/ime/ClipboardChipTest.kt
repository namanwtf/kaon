package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the copied-text chip offers: only recent text, nothing that is not text, and nothing private shown in full. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardChipTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = 1_800_000_000_000L

    /** Puts [clip] on the simulated clipboard as copied at [copiedAt] (the system stamps a clip when it is copied; so does the simulation, with its own clock). */
    private fun copy(clip: ClipData, copiedAt: Long) {
        val cm = app.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(clip)
        ClipDescription::class.java.getMethod("setTimestamp", Long::class.javaPrimitiveType).invoke(cm.primaryClipDescription, copiedAt)
    }

    @Test
    fun onlyAClipFromTheLastMinuteIsOffered() {
        assertTrue(ClipboardChip.fresh(now - 1_000, now))
        assertTrue(ClipboardChip.fresh(now - 59_999, now))
        assertFalse(ClipboardChip.fresh(now - 60_000, now))
        assertFalse(ClipboardChip.fresh(now + 5_000, now), "a clip from the future (the clock was changed) is not offered")
        assertFalse(ClipboardChip.fresh(0L, now), "a clip without a time is not offered")
    }

    @Test
    fun recentTextIsReadAndOlderTextIsNot() {
        copy(ClipData.newPlainText("note", "See you at five"), now - 10_000)
        val offer = assertNotNull(ClipboardChip.read(app, now))
        assertEquals("See you at five", offer.text)
        assertFalse(offer.hidden)
        assertEquals(10_000, offer.ageMs)
        assertEquals("See you at five", offer.preview)

        copy(ClipData.newPlainText("note", "old news"), now - 120_000)
        assertNull(ClipboardChip.read(app, now))
    }

    @Test
    fun anEmptyClipboardOrAClipThatIsNotTextIsNoOffer() {
        assertNull(ClipboardChip.read(app, now))
        copy(ClipData("picture", arrayOf("image/png"), ClipData.Item(android.net.Uri.parse("content://x/y.png"))), now - 1_000)
        assertNull(ClipboardChip.read(app, now))
        copy(ClipData.newPlainText("blank", "   \n "), now - 1_000)
        assertNull(ClipboardChip.read(app, now))
    }

    @Test
    fun aClipTheCopyingAppMarkedSensitiveIsHidden() {
        val clip = ClipData.newPlainText("secret", "correct horse battery staple")
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        copy(clip, now - 1_000)
        val offer = assertNotNull(ClipboardChip.read(app, now))
        assertTrue(offer.hidden)
        assertEquals("", offer.preview, "no preview of hidden text")
        assertEquals("correct horse battery staple", offer.text, "a tap still pastes it")
    }

    @Test
    fun passwordsAndCodesLookSecret() {
        for (s in listOf("482913", "1234", "12345678", "Tr0ub4dor&3", "hunter2!X", "aB3\$kLm9pQ")) assertTrue(ClipboardChip.looksSecret(s), s)
        for (s in listOf(
            "hello", "See you at five", "123", "123456789", "https://example.com/a1B2", "www.Example1.com", "name.Surname1@mail.com",
            "Hello world 2", "onlylowercaseletters", "MixedCaseWords", "", "   ",
        )) assertFalse(ClipboardChip.looksSecret(s), s)
        assertTrue(assertNotNull(ClipboardChip.offer("Tr0ub4dor&3", sensitive = false, ageMs = 0)).hidden)
    }

    @Test
    fun cardNumbersPassingTheLuhnCheckLookSecret() {
        for (s in listOf("4111 1111 1111 1111", "4111-1111-1111-1111", "4111111111111111", "my card 5500 0000 0000 0004 thanks", "378282246310005", "6011000990139424"))
            assertTrue(ClipboardChip.looksSecret(s), s)
        for (s in listOf("4111 1111 1111 1112", "1234 5678 9012 3456", "Order 123456789012 shipped"))
            assertFalse(ClipboardChip.looksSecret(s), "not a card number: $s")
        assertTrue(ClipboardChip.luhn("79927398713".padStart(12, '0')))
        assertFalse(ClipboardChip.luhn("1234"), "too short for a card")
    }

    @Test
    fun accountNumbersShapedLikeAnIbanLookSecret() {
        for (s in listOf("DE89 3704 0044 0532 0130 00", "DE89370400440532013000", "gb82 west 1234 5698 7654 32", "FR1420041010050500013M02606"))
            assertTrue(ClipboardChip.looksSecret(s), s)
        for (s in listOf("AB12 Main Street Apartment 4", "DE89 is the code for Germany"))
            assertFalse(ClipboardChip.looksSecret(s), "a sentence: $s")
    }

    @Test
    fun longTokensAndMixedWordsLookSecret() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
        for (s in listOf(jwt, "a".repeat(65), "abc1234567", "ABCD123456", "ghp_" + "x".repeat(36) + "1"))
            assertTrue(ClipboardChip.looksSecret(s), s)
        assertFalse(ClipboardChip.looksSecret("abc123456"), "nine characters of two kinds")
    }

    @Test
    fun ordinaryTextAddressesAndLinksAreShown() {
        for (s in listOf(
            "See you at five", "221B Baker Street, London NW1 6XE", "1600 Amphitheatre Parkway, Mountain View, CA 94043",
            "Meeting moved to 3pm", "https://example.com/watch?v=dQw4w9WgXcQ&t=42s",
            "https://example.com/" + "path/".repeat(20) + "file1.html", "www.example.com/page2", "first.last2024@example.co.uk",
            "Thanks! Call me on +44 20 7946 0958", "Donaudampfschifffahrtsgesellschaftskapitän",
        )) assertFalse(ClipboardChip.looksSecret(s), s)
    }

    @Test
    fun aClipAlreadyDealtWithIsNotReadAndTheOfferKeepsItsTimeStamp() {
        copy(ClipData.newPlainText("note", "See you at five"), now - 10_000)
        val offer = assertNotNull(ClipboardChip.read(app, now))
        assertEquals(now - 10_000, offer.timestamp)
        val asked = ArrayList<Long>()
        assertNull(ClipboardChip.read(app, now) { asked += it; it == offer.timestamp })
        assertEquals(listOf(now - 10_000), asked, "asked with the clip's time stamp")
        assertNotNull(ClipboardChip.read(app, now) { false })
    }

    /**
     * Password managers set the mark on every Android version, not only on 13 and later where the constant was added: the
     * key is spelled out and the clipboard code asks no version (the simulated devices of these tests are recent ones).
     */
    @Test
    fun theSensitiveMarkIsHonouredOnEveryAndroidVersion() {
        assertEquals("android.content.extra.IS_SENSITIVE", ClipboardChip.EXTRA_IS_SENSITIVE)
        val clip = ClipData.newPlainText("secret", "my note")
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        copy(clip, now - 1_000)
        assertTrue(assertNotNull(ClipboardChip.read(app, now)).hidden)
        val source = io.github.namanwtf.kaon.ui.withoutKotlinComments(
            java.io.File(io.github.namanwtf.kaon.ui.repoRoot(), "app/src/main/kotlin/io/github/namanwtf/kaon/ime/ClipboardChip.kt").readText(),
        )
        assertFalse("SDK_INT" in source || "Build.VERSION" in source, "the clipboard code must not depend on the Android version")
    }

    @Test
    fun htmlTextIsOfferedAsText() {
        copy(ClipData.newHtmlText("page", "Hello there", "<b>Hello</b> there"), now - 1_000)
        assertEquals("Hello there", assertNotNull(ClipboardChip.read(app, now)).text)
    }

    @Test
    fun thePreviewIsOneShortLine() {
        val offer = assertNotNull(ClipboardChip.offer("  first line\n\n second\tline  " + "x".repeat(200), sensitive = false, ageMs = 0))
        assertFalse('\n' in offer.preview || '\t' in offer.preview)
        assertTrue(offer.preview.startsWith("first line second line"))
        assertTrue(offer.preview.length <= 80)
        assertNull(ClipboardChip.offer("y".repeat(ClipboardChip.MAX_CHARS + 1), sensitive = false, ageMs = 0), "a whole document is not offered")
    }
}
