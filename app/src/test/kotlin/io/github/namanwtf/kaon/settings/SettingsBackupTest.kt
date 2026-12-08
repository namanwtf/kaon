package io.github.namanwtf.kaon.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import org.json.JSONObject
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Save settings to a file" and "Restore settings from a file": settings only, and a file is checked before it changes anything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
    private val prefs = KaonPrefs(raw)
    private val layouts = setOf("en_qwerty", "de_qwertz", "hi_latn_qwerty", "hi_inscript")
    private val K = KaonPrefs.Keys

    @Before fun clean() { raw.edit().clear().commit() }

    private fun file(settings: String) = """{"format":"kaon-settings","version":1,"settings":$settings}"""

    /** Every key with the type of its default, read from [KaonPrefs.Defaults] (the test may use reflection, the app does not). */
    private fun defaults(): Map<String, Any> {
        val out = HashMap<String, Any>()
        for (f in KaonPrefs.Keys::class.java.declaredFields) {
            if (!java.lang.reflect.Modifier.isStatic(f.modifiers) || f.type != String::class.java) continue
            f.isAccessible = true
            val key = f.get(null) as String
            if (key !in KaonPrefs.Keys.ALL) continue
            val d = KaonPrefs.Defaults::class.java.getDeclaredField(f.name).also { it.isAccessible = true }.get(KaonPrefs.Defaults)
            out[key] = d
        }
        return out
    }

    @Test fun everySettingIsKnownWithItsType() {
        val d = defaults()
        assertEquals(KaonPrefs.Keys.ALL.toSet(), d.keys, "every key has a default of the same name")
        for ((key, value) in d) when (value) {
            is Boolean -> assertTrue(key !in SettingsBackup.NUMBERS && key !in SettingsBackup.CHOICES && key !in SettingsBackup.TEXTS, "$key is a switch")
            is Int -> assertTrue(SettingsBackup.NUMBERS[key]?.contains(value) == true, "$key: a number, add it to SettingsBackup.NUMBERS with its range")
            is String -> assertTrue(
                SettingsBackup.CHOICES[key]?.contains(value) == true || key in SettingsBackup.TEXTS,
                "$key: a text setting, add it to SettingsBackup.CHOICES (with every choice) or TEXTS",
            )
            else -> error("$key has a default of an unexpected type")
        }
        // and each default is accepted as it is
        for ((key, value) in d) assertEquals(value, SettingsBackup.check(key, value, layouts), key)
    }

    @Test fun aSavedFileRestoresExactlyWhatWasSet() {
        prefs.sound = true
        prefs.soundVolume = 70
        prefs.keyHeightPercent = 120
        prefs.keyLabelSize = 125
        prefs.lightMode = "always"
        prefs.splitKeyboard = "off"
        prefs.enabledLayouts = listOf("en_qwerty", "hi_latn_qwerty")
        prefs.currentLayout = "hi_latn_qwerty"
        prefs.rememberAppLanguage = true
        prefs.kaomojiTab = false
        val before = raw.all.filterKeys { it in KaonPrefs.Keys.ALL }
        val out = ByteArrayOutputStream()
        val count = SettingsBackup.save(raw, out)
        assertEquals(before.size, count)

        raw.edit().clear().commit()
        prefs.haptics = false // something changed since: the restore puts it back to its default
        val r = SettingsBackup.restore(ByteArrayInputStream(out.toByteArray()), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(before.size, 0), r)
        assertEquals(before, raw.all)
        assertTrue(prefs.haptics)
    }

    @Test fun onlySettingsAreSaved() {
        prefs.sound = true
        raw.edit().putString("some_internal_state", "x").putInt("typed_total", 5).commit()
        val json = JSONObject(SettingsBackup.save(raw))
        assertEquals("kaon-settings", json.getString("format"))
        val keys = json.getJSONObject("settings").keys().asSequence().toList()
        assertEquals(listOf(K.SOUND), keys)
    }

    @Test fun unknownKeysAreIgnoredAndValuesClamped() {
        val r = SettingsBackup.restore(
            file(
                """{"from_the_future": true, "key_sound": true, "key_height_percent": 900, "vibration_strength": -5,
                   "key_label_size": 99.0, "sound_volume": 33.5, "theme_mode": "purple", "haptics_enabled": "yes",
                   "light_mode": "always", "split_gap": "wide"}""",
            ),
            raw, layouts,
        )
        assertEquals(SettingsBackup.Result.Restored(applied = 6, skipped = 4), r)
        assertTrue(prefs.sound)
        assertEquals(KaonPrefs.MAX_KEY_HEIGHT, raw.getInt(K.KEY_HEIGHT_PERCENT, 0), "clamped")
        assertEquals(0, raw.getInt(K.VIBRATION_STRENGTH, -1), "clamped")
        assertEquals(99, raw.getInt(K.KEY_LABEL_SIZE, 0))
        assertFalse(raw.contains(K.SOUND_VOLUME), "not a whole number")
        assertFalse(raw.contains(K.THEME_MODE), "not a choice")
        assertFalse(raw.contains(K.HAPTICS), "not a switch")
        assertFalse(raw.contains("from_the_future"))
        assertEquals("always", prefs.lightMode)
    }

    @Test fun languagesThisVersionDoesNotHaveAreLeftOut() {
        SettingsBackup.restore(file("""{"enabled_layouts": "xx_martian,de_qwertz,en_qwerty,de_qwertz", "current_layout": "xx_martian"}"""), raw, layouts)
        assertEquals(listOf("de_qwertz", "en_qwerty"), prefs.enabledLayouts)
        assertFalse(raw.contains(K.CURRENT_LAYOUT))
        // the open language must be one of those in use
        val r = SettingsBackup.restore(file("""{"enabled_layouts": "en_qwerty", "current_layout": "de_qwertz"}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 1), r)
        assertEquals("en_qwerty", prefs.currentLayout)
        // none left: the languages stay as they are by default
        SettingsBackup.restore(file("""{"enabled_layouts": "xx_martian"}"""), raw, layouts)
        assertEquals(listOf("en_qwerty"), prefs.enabledLayouts)
    }

    @Test fun aFileThatIsNotASettingsFileChangesNothing() {
        prefs.sound = true
        prefs.keyHeightPercent = 130
        val before = raw.all
        for (text in listOf("", "hello", "[1,2]", """{"format":"something-else","settings":{"key_sound":false}}""", """{"format":"kaon-settings"}""", "kaon learned words\nhello\t3")) {
            assertEquals(SettingsBackup.Result.NotSettings, SettingsBackup.restore(text, raw, layouts), text)
            assertEquals(before, raw.all)
        }
        val huge = ByteArrayInputStream(ByteArray(SettingsBackup.MAX_BYTES + 10) { ' '.code.toByte() })
        assertEquals(SettingsBackup.Result.NotSettings, SettingsBackup.restore(huge, raw, layouts))
        assertEquals(before, raw.all)
    }

    @Test fun aPhotoThemeIsNamedButNeverRestored() {
        prefs.keyboardTheme = ThemeGallery.PHOTO
        val saved = SettingsBackup.save(raw)
        assertEquals(ThemeGallery.PHOTO, JSONObject(saved).getJSONObject("settings").getString(K.KEYBOARD_THEME))
        // on a phone with another theme, that theme stays (the photo is not in the file)
        raw.edit().clear().commit()
        val other = ThemeGallery.all.first { it.id != ThemeGallery.PHOTO }.id
        prefs.keyboardTheme = other
        SettingsBackup.restore(saved, raw, layouts)
        assertEquals(other, prefs.keyboardTheme)
        // a theme this version has is restored
        SettingsBackup.restore(file("""{"keyboard_theme": "$other"}"""), raw, layouts)
        assertEquals(other, prefs.keyboardTheme)
        SettingsBackup.restore(file("""{"keyboard_theme": "no_such_theme"}"""), raw, layouts)
        assertFalse(raw.contains(K.KEYBOARD_THEME))
    }
}
