package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: EmojiStore

    @Before
    fun setUp() {
        context.getSharedPreferences(EmojiStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        store = EmojiStore.from(context)
    }

    @Test
    fun recentsAreNewestFirstAndEachOnce() {
        store.addRecent("😀")
        store.addRecent("🍕")
        store.addRecent("😀")
        assertEquals(listOf("😀", "🍕"), store.recents())
    }

    @Test
    fun recentsAreCapped() {
        for (i in 0 until 45) store.addRecent(String(Character.toChars(0x1F600 + i)))
        val r = store.recents()
        assertEquals(EmojiStore.MAX_RECENTS, r.size)
        assertEquals(String(Character.toChars(0x1F600 + 44)), r.first())
    }

    @Test
    fun aRecentCanBeRemoved() {
        store.addRecent("😀")
        store.addRecent("🍕")
        store.removeRecent("😀")
        assertEquals(listOf("🍕"), store.recents())
        store.removeRecent("not there")
        assertEquals(listOf("🍕"), store.recents())
    }

    @Test
    fun sequencesWithJoinersSurviveTheRoundTrip() {
        store.addRecent("👨‍👩‍👧‍👦")
        store.addRecent("🏴󠁧󠁢󠁥󠁮󠁧󠁿")
        assertEquals(listOf("🏴󠁧󠁢󠁥󠁮󠁧󠁿", "👨‍👩‍👧‍👦"), store.recents())
    }

    @Test
    fun skinTonesAreRememberedPerEmoji() {
        store.setTone("👋", 3)
        store.setTone("👍", 0)
        assertEquals(3, store.tone("👋"))
        assertEquals(0, store.tone("👍"))
        assertEquals(-1, store.tone("🤝"))
        store.setTone("👋", -1)
        assertEquals(-1, store.tone("👋"))
        assertEquals(0, store.tone("👍"))
    }

    @Test
    fun clearForgetsRecentsAndTones() {
        store.addRecent("😀")
        store.setTone("👋", 2)
        store.clear()
        assertEquals(emptyList(), store.recents())
        assertEquals(-1, store.tone("👋"))
    }

    @Test
    fun itLivesApartFromTheSettingsSoResetAllLeavesItAlone() {
        store.addRecent("😀")
        KaonPrefs.from(context).resetAll()
        assertEquals(listOf("😀"), EmojiStore.from(context).recents())
    }
}
