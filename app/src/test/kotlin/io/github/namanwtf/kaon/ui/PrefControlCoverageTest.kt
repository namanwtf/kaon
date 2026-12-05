package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.GestureKind
import io.github.namanwtf.kaon.ui.state.GestureMotion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrefControlCoverageTest {
    @Test
    fun everyPreferenceKeyIsInTheControlTableExactlyOnce() {
        val tableKeys = PREF_CONTROLS.map { it.key }
        assertEquals(tableKeys.size, tableKeys.toSet().size, "a key is listed twice")
        assertEquals(KaonPrefs.Keys.ALL.toSet(), tableKeys.toSet(), "keys without a control, or controls for unknown keys")
    }

    @Test
    fun theStillFrameShownWithoutAnimationsShowsTheGesture() {
        for (kind in GestureKind.entries) {
            val f = GestureMotion.frame(kind, GestureMotion.STILL_T)
            assertTrue(f.touch > 0.7f, "$kind: finger down")
            assertTrue(f.effect > 0.5f, "$kind: effect visible")
        }
    }
}
