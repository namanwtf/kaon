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
    fun thePreviewIsOneShortLine() {
        val offer = assertNotNull(ClipboardChip.offer("  first line\n\n second\tline  " + "x".repeat(200), sensitive = false, ageMs = 0))
        assertFalse('\n' in offer.preview || '\t' in offer.preview)
        assertTrue(offer.preview.startsWith("first line second line"))
        assertTrue(offer.preview.length <= 80)
        assertNull(ClipboardChip.offer("y".repeat(ClipboardChip.MAX_CHARS + 1), sensitive = false, ageMs = 0), "a whole document is not offered")
    }
}
