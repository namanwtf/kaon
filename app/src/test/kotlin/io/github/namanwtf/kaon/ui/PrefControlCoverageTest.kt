package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.GestureKind
import io.github.namanwtf.kaon.ui.state.GestureMotion
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrefControlCoverageTest {
    /** The keys of the settings app's own state that are options the user can change (the rest is bookkeeping). */
    private fun uiPrefKeys(): Set<String> =
        UiPrefs::class.java.declaredFields
            .filter { it.name.startsWith("KEY_") && it.name != "KEY_GROUP_PREFIX" && java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .map { it.isAccessible = true; it.get(null) as String }
            .toSet()

    @Test
    fun everyPreferenceKeyIsInTheRegistryExactlyOnce() {
        val tableKeys = PREF_CONTROLS.map { it.key }
        assertEquals(tableKeys.size, tableKeys.toSet().size, "a key is listed twice: ${tableKeys.groupBy { it }.filterValues { it.size > 1 }.keys}")
        val expected = KaonPrefs.Keys.ALL.toSet() + (uiPrefKeys() - SettingsRegistry.notSettings)
        assertEquals(expected, tableKeys.toSet(), "keys without a registry entry, or entries for unknown keys")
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
