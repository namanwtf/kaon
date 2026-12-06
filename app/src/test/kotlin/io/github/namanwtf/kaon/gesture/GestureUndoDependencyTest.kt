package io.github.namanwtf.kaon.gesture

import android.text.InputType
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Swipe right to undo" belongs to "swipe left to delete": the settings row is greyed out without it, so the gesture is off too. */
class GestureUndoDependencyTest {
    private val prefs = KaonPrefs(FakeSharedPreferences())
    private val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)

    @Test
    fun undoNeedsDeleteToBeOn() {
        prefs.gestureSwipeRightUndo = true
        prefs.gestureSwipeLeftDelete = true
        assertTrue(GestureConfig.from(prefs, profile).swipeRightUndo)
        prefs.gestureSwipeLeftDelete = false
        assertFalse(GestureConfig.from(prefs, profile).swipeRightUndo, "its row shows as disabled, so it must not stay active")
        assertFalse(GestureConfig.from(prefs, profile).swipeLeftDelete)
    }
}
