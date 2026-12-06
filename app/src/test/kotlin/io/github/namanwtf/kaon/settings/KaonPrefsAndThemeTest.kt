package io.github.namanwtf.kaon.settings

import android.content.SharedPreferences
import io.github.namanwtf.kaon.keyboard.theme.DynamicPalette
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** In-memory SharedPreferences, so [KaonPrefs] can be tested without Android. */
class FakeSharedPreferences : SharedPreferences {
    val map = HashMap<String, Any?>()
    private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = map
    override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners += l }
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners -= l }

    val listenerCount get() = listeners.size

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private var clear = false
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            val changed = ArrayList<String?>()
            if (clear) { map.clear(); changed += null }
            for ((k, v) in pending) {
                if (v == null) map.remove(k) else map[k] = v
                changed += k
            }
            for (k in changed) for (l in listeners.toList()) l.onSharedPreferenceChanged(this@FakeSharedPreferences, k)
        }
    }
}

class KaonPrefsTest {
    private val fake = FakeSharedPreferences()
    private val prefs = KaonPrefs(fake)

    @Test
    fun defaultsAreTheDocumentedOnes() {
        assertTrue(prefs.haptics)
        assertEquals(0, prefs.vibrationStrength) // the platform's keyboard tap; a custom buzz is opt-in
        assertFalse(prefs.sound)
        assertTrue(prefs.keyPreview)
        assertFalse(prefs.numberRow)
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertTrue(prefs.dynamicColor)
        assertFalse(prefs.amoledBlack)
        assertEquals(100, prefs.keyHeightPercent)
        assertFalse(prefs.oneHanded)
        assertTrue(prefs.oneHandedRight)
        assertTrue(prefs.autoCapitalise)
        assertTrue(prefs.autoCorrect)
        assertTrue(prefs.suggestions)
        assertFalse(prefs.swipeTyping) // opt-in in 0.1.2 (see SwipeDefaultTest)
        assertTrue(prefs.gestureFlickUp && prefs.gestureSwipeDownSymbols && prefs.gestureTrackpad)
        assertFalse(prefs.gestureSwipeLeftDelete) // opt-in: a glide must not delete a word
        assertTrue(prefs.gestureSwipeRightUndo)
        assertFalse(prefs.incognitoForce)
        assertEquals(listOf("en_qwerty"), prefs.enabledLayouts)
    }

    @Test
    fun valuesRoundTrip() {
        prefs.haptics = false
        prefs.vibrationStrength = 80
        prefs.themeMode = ThemeMode.DARK
        prefs.amoledBlack = true
        prefs.oneHanded = true
        prefs.oneHandedRight = false
        prefs.keyHeightPercent = 120
        prefs.incognitoForce = true
        assertFalse(prefs.haptics)
        assertEquals(80, prefs.vibrationStrength)
        assertEquals(ThemeMode.DARK, prefs.themeMode)
        assertTrue(prefs.amoledBlack)
        assertTrue(prefs.oneHanded)
        assertFalse(prefs.oneHandedRight)
        assertEquals(120, prefs.keyHeightPercent)
        assertTrue(prefs.incognitoForce)
    }

    @Test
    fun numbersAreClampedToTheirRange() {
        prefs.vibrationStrength = 500
        assertEquals(100, prefs.vibrationStrength)
        prefs.keyHeightPercent = 10
        assertEquals(KaonPrefs.MIN_KEY_HEIGHT, prefs.keyHeightPercent)
        fake.map[KaonPrefs.Keys.KEY_HEIGHT_PERCENT] = 9000
        assertEquals(KaonPrefs.MAX_KEY_HEIGHT, prefs.keyHeightPercent)
        fake.map[KaonPrefs.Keys.LONG_PRESS_DELAY_MS] = 5
        assertEquals(150, prefs.longPressDelayMs)
    }

    @Test
    fun anUnknownThemeNameFallsBackToSystem() {
        fake.map[KaonPrefs.Keys.THEME_MODE] = "neon"
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
    }

    @Test
    fun enabledLayoutsAreParsedCleanedAndNeverEmpty() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        assertEquals(listOf("en_qwerty", "de_qwertz"), prefs.enabledLayouts)
        fake.map[KaonPrefs.Keys.ENABLED_LAYOUTS] = " ru ,, ru , el "
        assertEquals(listOf("ru", "el"), prefs.enabledLayouts)
        fake.map[KaonPrefs.Keys.ENABLED_LAYOUTS] = ""
        assertEquals(listOf("en_qwerty"), prefs.enabledLayouts)
    }

    @Test
    fun listenersHearAboutChangesUntilRemoved() {
        val seen = ArrayList<String?>()
        val l = KaonPrefs.Listener { seen += it }
        prefs.addListener(l)
        prefs.numberRow = true
        prefs.sound = true
        assertEquals(listOf<String?>(KaonPrefs.Keys.NUMBER_ROW, KaonPrefs.Keys.SOUND), seen)
        prefs.removeListener(l)
        prefs.sound = false
        assertEquals(2, seen.size)
        assertEquals(0, fake.listenerCount)
    }

    @Test
    fun resetAllRestoresDefaults() {
        prefs.haptics = false
        prefs.numberRow = true
        prefs.resetAll()
        assertTrue(prefs.haptics)
        assertFalse(prefs.numberRow)
    }

    @Test
    fun everyKeyHasAUniqueName() {
        assertEquals(KaonPrefs.Keys.ALL.size, KaonPrefs.Keys.ALL.toSet().size)
        assertTrue(KaonPrefs.Keys.ALL.containsAll(listOf(
            KaonPrefs.Keys.HAPTICS, KaonPrefs.Keys.SOUND, KaonPrefs.Keys.NUMBER_ROW, KaonPrefs.Keys.THEME_MODE,
            KaonPrefs.Keys.DYNAMIC_COLOR, KaonPrefs.Keys.KEY_HEIGHT_PERCENT, KaonPrefs.Keys.ONE_HANDED,
            KaonPrefs.Keys.AUTO_CAPITALISE, KaonPrefs.Keys.AUTO_CORRECT, KaonPrefs.Keys.SUGGESTIONS,
            KaonPrefs.Keys.SWIPE_TYPING, KaonPrefs.Keys.GESTURE_FLICK_UP, KaonPrefs.Keys.GESTURE_SWIPE_LEFT_DELETE,
            KaonPrefs.Keys.GESTURE_SWIPE_DOWN_SYMBOLS, KaonPrefs.Keys.GESTURE_TRACKPAD, KaonPrefs.Keys.VIBRATION_STRENGTH,
            KaonPrefs.Keys.INCOGNITO_FORCE,
        )))
    }
}

class KeyboardThemesTest {
    private val palette = DynamicPalette(
        neutral1_0 = 0xFFFFFFFF.toInt(), neutral1_10 = 0xFFFBFDF8.toInt(), neutral1_50 = 0xFFF0F2EC.toInt(),
        neutral1_100 = 0xFFE2E4DE.toInt(), neutral1_200 = 0xFFC6C9C3.toInt(), neutral1_300 = 0xFFAAADA8.toInt(),
        neutral1_700 = 0xFF454843.toInt(), neutral1_800 = 0xFF2F312D.toInt(), neutral1_900 = 0xFF1A1C19.toInt(),
        neutral2_100 = 0xFFDDE5DB.toInt(), neutral2_200 = 0xFFC1C9BF.toInt(), neutral2_700 = 0xFF414942.toInt(),
        neutral2_800 = 0xFF2B322B.toInt(), accent1_100 = 0xFFB8F0B8.toInt(), accent1_200 = 0xFF9DD49E.toInt(),
        accent1_600 = 0xFF3A6A3E.toInt(), accent1_700 = 0xFF215129.toInt(), accent1_800 = 0xFF0B3A15.toInt(),
    )

    private fun allThemes(): Map<String, KeyboardTheme> = mapOf(
        "kaon dark" to KeyboardThemes.kaonDark(),
        "kaon amoled" to KeyboardThemes.kaonDark(amoled = true),
        "kaon light" to KeyboardThemes.kaonLight(),
        "dynamic dark" to KeyboardThemes.dynamic(true, false, palette),
        "dynamic amoled" to KeyboardThemes.dynamic(true, true, palette),
        "dynamic light" to KeyboardThemes.dynamic(false, false, palette),
    )

    @Test
    fun darkKaonThemeUsesTheBrandNavy() {
        assertEquals(0xFF070A14.toInt(), KeyboardThemes.kaonDark().background)
        assertEquals(0xFF4F8BFF.toInt(), KeyboardThemes.kaonDark().accentKeyFill)
    }

    @Test
    fun amoledIsPureBlackOnlyWhenAsked() {
        assertEquals(0xFF000000.toInt(), KeyboardThemes.kaonDark(amoled = true).background)
        assertEquals(0xFF000000.toInt(), KeyboardThemes.kaonDark(amoled = true).stripBackground)
        assertEquals(0xFF000000.toInt(), KeyboardThemes.dynamic(true, true, palette).background)
        assertNotEquals(0xFF000000.toInt(), KeyboardThemes.dynamic(true, false, palette).background)
    }

    @Test
    fun everyThemeIsReadable() {
        for ((name, t) in allThemes()) {
            assertTrue(KeyboardThemes.contrast(t.keyText, t.keyFill) >= 4.5, "$name key text")
            assertTrue(KeyboardThemes.contrast(t.specialKeyText, t.specialKeyFill) >= 4.5, "$name special key text")
            assertTrue(KeyboardThemes.contrast(t.accentKeyText, t.accentKeyFill) >= 4.5, "$name enter key")
            assertTrue(KeyboardThemes.contrast(t.stripText, t.stripBackground) >= 4.5, "$name strip text")
            assertTrue(KeyboardThemes.contrast(t.popupHighlightText, t.popupHighlightFill) >= 4.5, "$name popup highlight")
            assertTrue(KeyboardThemes.contrast(t.popupText, t.popupFill) >= 4.5, "$name popup")
            assertTrue(KeyboardThemes.contrast(t.previewText, t.previewFill) >= 4.5, "$name preview")
            assertTrue(KeyboardThemes.contrast(t.hintText, t.keyFill) >= 3.0, "$name hint")
        }
    }

    @Test
    fun aPressedKeyLooksDifferentInEveryTheme() {
        for ((name, t) in allThemes()) {
            assertNotEquals(t.keyFill, t.keyFillPressed, "$name key")
            assertNotEquals(t.specialKeyFill, t.specialKeyFillPressed, "$name special key")
            assertNotEquals(t.accentKeyFill, t.accentKeyFillPressed, "$name enter key")
            assertTrue(KeyboardThemes.contrast(t.keyText, t.keyFillPressed) >= 3.0, "$name key text while pressed")
            assertTrue(KeyboardThemes.contrast(t.specialKeyText, t.specialKeyFillPressed) >= 3.0, "$name special text while pressed")
            assertTrue(KeyboardThemes.contrast(t.accentKeyText, t.accentKeyFillPressed) >= 3.0, "$name enter text while pressed")
        }
    }

    @Test
    fun keysAreDistinguishableFromTheBackground() {
        for ((name, t) in allThemes()) {
            assertTrue(KeyboardThemes.contrast(t.keyFill, t.background) >= 1.1, "$name key vs background")
        }
    }

    @Test
    fun theSpecialKeysOfTheDarkThemesStandOutFromTheBackground() {
        // shift, delete, ?123 and the globe were 1.10:1 against the background in the Kaon dark themes
        for ((name, t) in allThemes()) {
            if (!t.isDark) continue
            assertTrue(KeyboardThemes.contrast(t.specialKeyFill, t.background) >= 1.4, "$name special vs background")
            // and the special key is a press away from itself: the pressed fill is clearly different
            assertTrue(KeyboardThemes.contrast(t.specialKeyFillPressed, t.specialKeyFill) >= 1.2, "$name special pressed vs resting")
        }
    }

    @Test
    fun theSpecialKeysAreNotHeavyEither() {
        // not brighter than a step above the letter keys: they must not out-shout the letters
        for ((name, t) in allThemes()) {
            if (!t.isDark) continue
            assertTrue(KeyboardThemes.contrast(t.specialKeyFill, t.keyFill) <= 1.6, "$name special vs letter keys")
        }
    }

    @Test
    fun darkAndLightFlagsMatchTheColours() {
        for ((name, t) in allThemes()) {
            val dark = KeyboardThemes.luminance(t.background) < 0.2
            assertEquals(dark, t.isDark, name)
        }
    }

    @Test
    fun resolveHonoursModeSystemSettingAndDynamicChoice() {
        val dark = KeyboardThemes.resolve(ThemeMode.DARK, false, false, false, null)
        assertTrue(dark.isDark)
        assertFalse(KeyboardThemes.resolve(ThemeMode.LIGHT, true, false, false, null).isDark)
        assertTrue(KeyboardThemes.resolve(ThemeMode.SYSTEM, true, false, false, null).isDark)
        assertFalse(KeyboardThemes.resolve(ThemeMode.SYSTEM, false, false, false, null).isDark)
        // dynamic colours requested but unavailable: the Kaon palette
        assertEquals(KeyboardThemes.kaonDark(), KeyboardThemes.resolve(ThemeMode.DARK, false, true, false, null))
        // dynamic colours available and wanted
        assertEquals(KeyboardThemes.dynamic(true, false, palette), KeyboardThemes.resolve(ThemeMode.DARK, false, true, false, palette))
        // dynamic colours available but not wanted
        assertEquals(KeyboardThemes.kaonLight(), KeyboardThemes.resolve(ThemeMode.LIGHT, false, false, false, palette))
    }

    @Test
    fun amoledIsIgnoredInLightMode() {
        assertEquals(KeyboardThemes.kaonLight(), KeyboardThemes.resolve(ThemeMode.LIGHT, false, false, true, null))
        val dyn = KeyboardThemes.resolve(ThemeMode.LIGHT, false, true, true, palette)
        assertFalse(dyn.isDark)
    }

    @Test
    fun blendingGoesFromOneThemeToTheOther() {
        val a = KeyboardThemes.kaonDark()
        val b = KeyboardThemes.kaonLight()
        assertSame(a, KeyboardTheme.blend(a, b, 0f))
        assertSame(b, KeyboardTheme.blend(a, b, 1f))
        val mid = KeyboardTheme.blend(a, b, 0.5f)
        assertNotEquals(a.background, mid.background)
        assertNotEquals(b.background, mid.background)
        val lum = KeyboardThemes.luminance(mid.background)
        assertTrue(lum > KeyboardThemes.luminance(a.background) && lum < KeyboardThemes.luminance(b.background))
    }

    @Test
    fun colourInterpolationIsPerChannel() {
        assertEquals(0xFF000000.toInt(), KeyboardTheme.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), KeyboardTheme.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        val mid = KeyboardTheme.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f)
        assertEquals(0xFF, mid ushr 24)
        assertEquals(0x80, (mid shr 16) and 0xFF)
        assertEquals(0x80, mid and 0xFF)
        assertEquals(0x00FF0000, KeyboardTheme.lerpColor(0x00FF0000, 0x00FF0000, 0.3f) and 0x00FFFFFF)
    }

    @Test
    fun themeModeIdsRoundTrip() {
        for (m in ThemeMode.entries) assertEquals(m, ThemeMode.fromId(m.id))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromId(null))
    }
}
