package io.github.namanwtf.kaon.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.keyboard.touch.TouchModelStore
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Settings, Typing, "Reset how you type": the reset runs off the main thread (it may wait for a save of the same file), and the
 * row then says it is done.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ResetHowYouTypeTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun realStore() = TouchModelStore.replaceForTests(null)

    @Test
    fun theResetRunsOffTheMainThread() {
        var resetOn: Thread? = null
        val store = TouchModelStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler(), 0L, deleted = { resetOn = Thread.currentThread() })
        store.loadNow()
        store.model.learn(store.model.profile("en_qwerty|w416"), "a", 0.1f, 0.1f)
        TouchModelStore.replaceForTests(store)
        val prefs = KaonPrefs.from(context)
        rule.setContent { KaonTheme(io.github.namanwtf.kaon.ui.state.UiThemeSpec(dark = false, dynamic = false, amoled = false)) { TypingScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText("Reset how you type").performScrollTo().performClick()
        rule.onNodeWithText("Reset").performClick()
        rule.waitUntil(5_000) { resetOn != null }
        val thread = assertNotNull(resetOn)
        assertTrue(thread !== Looper.getMainLooper().thread, "the reset ran on ${thread.name}, the main thread")
        assertEquals(0L, store.model.totalTaps)
        rule.waitUntil(5_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Done. The keys have their standard edges again.")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
