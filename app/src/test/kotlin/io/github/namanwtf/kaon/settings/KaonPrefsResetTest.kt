package io.github.namanwtf.kaon.settings

import android.content.SharedPreferences
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Like Android before 11: [SharedPreferences.Editor.clear] does not notify the change listeners, but removing a key does
 * (which is what SharedPreferencesImpl does on every version).
 */
class SilentClearPrefs(private val inner: FakeSharedPreferences) : SharedPreferences by inner {
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by inner.edit() {
        override fun clear(): SharedPreferences.Editor {
            inner.map.clear()
            return this
        }
    }
}

class ResetNotificationTest {
    @Test
    fun resetAllReachesEveryKaonPrefsInstanceEvenWhenClearIsSilent() {
        val file = SilentClearPrefs(FakeSharedPreferences())
        // the keyboard service and the settings each build their own KaonPrefs over the same file
        val settings = KaonPrefs(file)
        val service = KaonPrefs(file)
        settings.haptics = false
        settings.keyHeightPercent = 80
        val heard = ArrayList<String?>()
        service.addListener { heard += it }

        settings.resetAll()

        assertTrue(service.haptics, "back to the default")
        assertEquals(KaonPrefs.Defaults.KEY_HEIGHT_PERCENT, service.keyHeightPercent)
        assertTrue(KaonPrefs.Keys.HAPTICS in heard && KaonPrefs.Keys.KEY_HEIGHT_PERCENT in heard, "the other instance was told: $heard")
    }

    @Test
    fun resetAllKeepsNothingBehind() {
        val fake = FakeSharedPreferences()
        val prefs = KaonPrefs(fake)
        prefs.haptics = false
        prefs.enabledLayouts = listOf("de_qwertz")
        prefs.resetAll()
        // no setting is left; only the step of the settings upgrade done, which is not a setting (nothing left to upgrade)
        assertEquals(mapOf<String, Any?>(KaonPrefs.PREFS_VERSION to KaonPrefs.CURRENT_PREFS_VERSION), fake.map.toMap(), "${fake.map}")
        assertFalse(prefs.oneHanded)
    }
}

class KeysListTest {
    @Test
    fun keysAllListsEveryKeyConstant() {
        val declared = KaonPrefs.Keys::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java && it.name != "ALL" }
            .map { it.get(null) as String }
        assertTrue(declared.isNotEmpty())
        assertEquals(declared.toSet(), KaonPrefs.Keys.ALL.toSet(), "a key constant is missing from Keys.ALL (or the reverse)")
        assertEquals(KaonPrefs.Keys.ALL.size, KaonPrefs.Keys.ALL.toSet().size, "Keys.ALL has a duplicate")
    }
}
