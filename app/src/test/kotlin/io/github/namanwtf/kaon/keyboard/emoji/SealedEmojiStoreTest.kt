package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.SealedText
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The recent emoji and skin tones are kept encrypted, and the plain values of 0.1.8 move over on their first read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SealedEmojiStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: SharedPreferences
    private val sealer = FakeSealer()

    @Before
    fun setUp() {
        prefs = context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    private fun raw(key: String) = prefs.getString(key, null)

    @Test
    fun recentsAndTonesAreStoredEncrypted() {
        val store = EmojiStore(prefs, sealer)
        store.addRecent("🍕")
        store.setTone("👋", 3)
        assertTrue(SealedText.isSealed(raw("recents")!!))
        assertTrue(SealedText.isSealed(raw("tones")!!))
        assertFalse("🍕" in raw("recents")!!)
        val again = EmojiStore(prefs, sealer)
        assertEquals(listOf("🍕"), again.recents())
        assertEquals(3, again.tone("👋"))
    }

    @Test
    fun thePlainValuesOf018AreKeptAndStoredEncryptedOnce() {
        prefs.edit().putString("recents", "😀\n🍕").putString("tones", "👋\t2").commit()
        val store = EmojiStore(prefs, sealer)
        assertEquals(listOf("😀", "🍕"), store.recents())
        assertEquals(2, store.tone("👋"))
        assertTrue(SealedText.isSealed(raw("recents")!!))
        assertTrue(SealedText.isSealed(raw("tones")!!))
        val seals = sealer.seals
        repeat(5) { store.recents() }
        assertEquals(seals, sealer.seals, "moved once")
        assertEquals(listOf("😀", "🍕"), EmojiStore(prefs, sealer).recents())
    }

    @Test
    fun readingIsCachedNotDecryptedOnEveryLook() {
        val store = EmojiStore(prefs, sealer)
        store.addRecent("😀")
        val opens = sealer.opens
        repeat(20) { store.recents() }
        assertEquals(opens, sealer.opens)
    }

    @Test
    fun aLostKeyForgetsTheValuesWithoutACrash() {
        EmojiStore(prefs, sealer).apply {
            addRecent("😀")
            setTone("👋", 1)
        }
        val other = FakeSealer().apply { loseKey() }
        val store = EmojiStore(prefs, other)
        assertEquals(emptyList(), store.recents())
        assertEquals(-1, store.tone("👋"))
        assertNull(raw("recents"))
        store.addRecent("🍕")
        assertEquals(listOf("🍕"), EmojiStore(prefs, other).recents())
    }

    @Test
    fun aKeystoreThatFailsNowLeavesTheStoredValuesAlone() {
        EmojiStore(prefs, sealer).addRecent("😀")
        val before = raw("recents")
        val failing = FakeSealer().apply { unavailable = true }
        val store = EmojiStore(prefs, failing)
        assertEquals(emptyList(), store.recents())
        store.addRecent("🍕")
        store.setTone("👋", 1)
        assertEquals(before, raw("recents"), "not overwritten")
        assertEquals(listOf("😀"), EmojiStore(prefs, sealer).recents())
    }

    @Test
    fun clearRemovesBoth() {
        val store = EmojiStore(prefs, sealer)
        store.addRecent("😀")
        store.setTone("👋", 1)
        store.clear()
        assertNull(raw("recents"))
        assertNull(raw("tones"))
    }

    @Test
    fun aListThatCouldNotBeReadIsNeverReplacedEvenWhenSealingWorks() {
        EmojiStore(prefs, sealer).apply {
            addRecent("😀")
            setTone("👋", 2)
        }
        val before = raw("recents")
        val tonesBefore = raw("tones")
        val flaky = FakeSealer().apply { openUnavailable = true } // the same key: opening fails now, sealing works
        val store = EmojiStore(prefs, flaky)
        store.addRecent("🍕")
        store.removeRecent("😀")
        store.setTone("✋", 1)
        assertEquals(before, raw("recents"), "not replaced by a list that lacks what could not be read")
        assertEquals(tonesBefore, raw("tones"))
        flaky.openUnavailable = false
        store.addRecent("🍕")
        assertEquals(listOf("🍕", "😀"), store.recents())
        assertEquals(2, EmojiStore(prefs, sealer).tone("👋"))
    }

    @Test
    fun whileTheKeyIsNotReadyNothingWaitsForTheKeystoreAndNothingIsWritten() {
        EmojiStore(prefs, sealer).addRecent("😀")
        val before = raw("recents")
        val cold = FakeSealer().apply { ready = false }
        val store = EmojiStore(prefs, cold)
        assertEquals(emptyList(), store.recents())
        store.addRecent("🍕")
        store.setTone("👋", 1)
        assertEquals(0, cold.opens + cold.seals, "the main thread never used the Keystore")
        assertTrue(cold.prepares > 0, "the key is prepared in the background")
        assertEquals(before, raw("recents"))
        cold.ready = true
        assertEquals(listOf("😀"), store.recents())
        store.addRecent("🍕")
        assertEquals(listOf("🍕", "😀"), EmojiStore(prefs, sealer).recents())
    }
}
