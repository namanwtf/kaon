package io.github.namanwtf.kaon.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.BuildConfig
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Swipe typing is opt-in in the shipped builds: its neural model is the only native code the keyboard runs, so with it off
 * nothing native runs when the keyboard opens. The unit tests run the debug variant, which ships the same default as release.
 * (The `qa` build type, the minified build CI installs, sets the default to on so that the model is still exercised under
 * R8; it is never published and no unit test runs against it.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SwipeDefaultTest {

    @Test
    fun theShippedDefaultIsOff() {
        assertFalse(KaonPrefs.Defaults.SWIPE_TYPING)
        assertFalse(BuildConfig.SWIPE_TYPING_DEFAULT)
    }

    @Test
    fun aFreshInstallHasSwipeTypingOffAndItCanBeSwitchedOn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = KaonPrefs.from(context)
        assertFalse(prefs.swipeTyping)
        prefs.swipeTyping = true
        assertEquals(true, prefs.swipeTyping)
        prefs.resetAll()
        assertFalse(prefs.swipeTyping)
    }
}
