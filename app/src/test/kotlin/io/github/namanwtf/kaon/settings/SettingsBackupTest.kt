package io.github.namanwtf.kaon.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.AppLanguages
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

    @Before fun clean() {
        raw.edit().clear().commit()
        context.getSharedPreferences(AppLanguages.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun file(settings: String, version: Int = 1) = """{"format":"kaon-settings","version":$version,"settings":$settings}"""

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
        for ((key, value) in d) when {
            // left out of a file on purpose (where the floating keyboard is): never saved, never restored
            key in SettingsBackup.NOT_SAVED -> assertTrue(key !in SettingsBackup.NUMBERS && key !in SettingsBackup.CHOICES && key !in SettingsBackup.TEXTS, "$key is not saved")
            value is Boolean -> assertTrue(key !in SettingsBackup.NUMBERS && key !in SettingsBackup.CHOICES && key !in SettingsBackup.TEXTS, "$key is a switch")
            value is Int -> assertTrue(SettingsBackup.NUMBERS[key]?.contains(value) == true, "$key: a number, add it to SettingsBackup.NUMBERS with its range")
            value is String -> assertTrue(
                SettingsBackup.CHOICES[key]?.contains(value) == true || key in SettingsBackup.TEXTS,
                "$key: a text setting, add it to SettingsBackup.CHOICES (with every choice) or TEXTS",
            )
            else -> error("$key has a default of an unexpected type")
        }
        // and each default is accepted as it is
        for ((key, value) in d) if (key !in SettingsBackup.NOT_SAVED) assertEquals(value, SettingsBackup.check(key, value, layouts), key)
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
        assertEquals(before, raw.all.filterKeys { it in KaonPrefs.Keys.ALL })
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

    // ---- the toolbar's buttons (editing tools) ----

    @Test fun theToolbarSettingsAreSavedAndRestored() {
        prefs.toolbarButton = true
        prefs.toolbarItems = listOf(ToolbarChoice.PASTE, ToolbarChoice.UNDO)
        prefs.toolbarClassic = true
        prefs.gestureTrackpadSelect = false
        val json = JSONObject(SettingsBackup.save(raw))
        assertEquals(SettingsBackup.VERSION, json.getInt("version"))
        assertEquals("paste,undo", json.getJSONObject("settings").getString(K.TOOLBAR_ITEMS))
        raw.edit().clear().commit()
        SettingsBackup.restore(json.toString(), raw, layouts)
        assertEquals(listOf(ToolbarChoice.PASTE, ToolbarChoice.UNDO), prefs.toolbarItems)
        assertTrue(prefs.toolbarButton)
        assertTrue(prefs.toolbarClassic)
        assertFalse(prefs.gestureTrackpadSelect)
        // an empty toolbar is a choice too; a button this version does not have is left out
        SettingsBackup.restore(file("""{"toolbar_items": ""}""", version = 2), raw, layouts)
        assertEquals(emptyList(), prefs.toolbarItems)
        // so is a value of separators only: nothing named, as ""
        for (v in listOf(",", " , ,")) {
            prefs.toolbarItems = listOf(ToolbarChoice.PASTE)
            assertEquals(SettingsBackup.Result.Restored(1, 0), SettingsBackup.restore(file("""{"toolbar_items": "$v"}""", version = 2), raw, layouts))
            assertEquals(emptyList(), prefs.toolbarItems, "'$v'")
        }
        SettingsBackup.restore(file("""{"toolbar_items": "undo, future_button,emoji,undo"}""", version = 2), raw, layouts)
        assertEquals(listOf(ToolbarChoice.UNDO, ToolbarChoice.EMOJI), prefs.toolbarItems)
        assertEquals(SettingsBackup.Result.Restored(0, 1), SettingsBackup.restore(file("""{"toolbar_items": 5}""", version = 2), raw, layouts))
        // only buttons of a newer version: the default buttons, never an empty toolbar
        prefs.toolbarItems = listOf(ToolbarChoice.PASTE)
        val r = SettingsBackup.restore(file("""{"toolbar_button": true, "toolbar_items": "future_button,another"}""", version = 3), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 1), r)
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems)
        SettingsBackup.restore(file("""{"toolbar_button": true, "toolbar_items": "future_button"}"""), raw, layouts)
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems, "a version 1 file naming buttons chose them: not the two of 0.1.13")
    }

    @Test fun aFileFromBeforeTheToolbarButtonsKeepsItsTwoButtons() {
        // saved by 0.1.14 (file version 1), with the toolbar on: the toolbar of that version, Emoji then Settings
        val r = SettingsBackup.restore(file("""{"toolbar_button": true}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 0), r, "the two buttons are not an entry of the file")
        assertTrue(prefs.toolbarButton)
        assertEquals(ToolbarChoice.CLASSIC, prefs.toolbarItems)
        assertFalse(prefs.toolbarClassic, "their own buttons, which they can change")
        // on and then off again (the switch is in the file): switched on later, it is the toolbar they knew
        SettingsBackup.restore(file("""{"toolbar_button": false}"""), raw, layouts)
        assertFalse(prefs.toolbarButton)
        prefs.toolbarButton = true
        assertEquals(ToolbarChoice.CLASSIC, prefs.toolbarItems)
        // never touched in that version: the new default
        SettingsBackup.restore(file("""{"key_sound": true}"""), raw, layouts)
        prefs.toolbarButton = true
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems)
        // a file of this version without buttons had the default ones
        SettingsBackup.restore(file("""{"toolbar_button": true}""", version = 2), raw, layouts)
        assertEquals(ToolbarChoice.DEFAULT, prefs.toolbarItems)
        // and buttons a version 1 file does name (a test build) are kept
        SettingsBackup.restore(file("""{"toolbar_button": true, "toolbar_items": "paste"}"""), raw, layouts)
        assertEquals(listOf(ToolbarChoice.PASTE), prefs.toolbarItems)
    }

    @Test fun aRestoreNeverLeavesTheSettingsToBeUpgradedAgain() {
        // settings never brought up to date (no prefs_version), then a file of this version with the toolbar on, default buttons
        assertFalse(raw.contains(KaonPrefs.PREFS_VERSION))
        SettingsBackup.restore(file("""{"toolbar_button": true}""", version = 2), raw, layouts)
        assertEquals(KaonPrefs.CURRENT_PREFS_VERSION, raw.getInt(KaonPrefs.PREFS_VERSION, 0))
        KaonPrefs(raw).migrate() // the next start of the keyboard or the settings
        assertEquals(ToolbarChoice.DEFAULT, KaonPrefs(raw).toolbarItems, "not turned into the two buttons of 0.1.13")
        // also a file of the old version, and a file with nothing usable in it
        raw.edit().clear().commit()
        SettingsBackup.restore(file("""{"toolbar_button": true}"""), raw, layouts)
        assertEquals(KaonPrefs.CURRENT_PREFS_VERSION, raw.getInt(KaonPrefs.PREFS_VERSION, 0))
        raw.edit().clear().commit()
        SettingsBackup.restore(file("""{"from_the_future": 1}"""), raw, layouts)
        assertEquals(KaonPrefs.CURRENT_PREFS_VERSION, raw.getInt(KaonPrefs.PREFS_VERSION, 0))
        // and it is never in the file
        assertFalse(KaonPrefs.PREFS_VERSION in JSONObject(SettingsBackup.save(raw)).getJSONObject("settings").keys().asSequence().toList())
    }

    @Test fun languagesThisVersionDoesNotHaveAreLeftOut() {
        SettingsBackup.restore(file("""{"enabled_layouts": "xx_martian,de_qwertz,en_qwerty,de_qwertz", "current_layout": "xx_martian"}"""), raw, layouts)
        assertEquals(listOf("de_qwertz", "en_qwerty"), prefs.enabledLayouts)
        assertFalse(raw.contains(K.CURRENT_LAYOUT))
        // the open language must be one of those in use
        val r = SettingsBackup.restore(file("""{"enabled_layouts": "en_qwerty", "current_layout": "de_qwertz"}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 0, openLanguageMoved = true), r, "said as it is, not as an entry left out")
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

    @Test fun theOpenLanguageIsAlwaysOneInUse() {
        // a file with only the open language: the languages go back to their default, so the open language does too
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        prefs.currentLayout = "en_qwerty"
        val r1 = SettingsBackup.restore(file("""{"current_layout": "de_qwertz"}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(0, 0, openLanguageMoved = true), r1)
        assertEquals(listOf("en_qwerty"), prefs.enabledLayouts)
        assertEquals("en_qwerty", prefs.currentLayout)
        // a file with only the languages: the keyboard opens in the first of them
        val r2 = SettingsBackup.restore(file("""{"enabled_layouts": "de_qwertz"}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 0), r2)
        assertEquals(listOf("de_qwertz"), prefs.enabledLayouts)
        assertEquals("de_qwertz", prefs.currentLayout)
        // and both, agreeing
        SettingsBackup.restore(file("""{"enabled_layouts": "de_qwertz,hi_inscript", "current_layout": "hi_inscript"}"""), raw, layouts)
        assertEquals("hi_inscript", prefs.currentLayout)
    }

    @Test fun aFileNeverLoosensPrivacyByLeavingAKeyOut() {
        prefs.incognitoForce = true
        prefs.learnPersonal = false
        prefs.learnTouch = false
        prefs.learnNames = false
        prefs.learnCorrections = false
        prefs.clipboardSuggest = false
        prefs.sound = true
        SettingsBackup.restore(file("""{"key_label_size": 120}"""), raw, layouts)
        assertTrue(prefs.incognitoForce)
        assertFalse(prefs.learnPersonal)
        assertFalse(prefs.learnTouch)
        assertFalse(prefs.learnNames)
        assertFalse(prefs.learnCorrections)
        assertFalse(prefs.clipboardSuggest)
        assertFalse(prefs.sound, "an ordinary setting goes back to its default")
        assertEquals(120, prefs.keyLabelSize)
        // every key kept is a real switch
        // (the clipboard history's switch is taken only off from a file: see below)
        for (key in SettingsBackup.KEEP_WHEN_MISSING) {
            assertTrue(key in KaonPrefs.Keys.ALL && SettingsBackup.check(key, false, layouts) == false, key)
            if (key != K.CLIPBOARD_HISTORY) assertTrue(SettingsBackup.check(key, true, layouts) == true, key)
        }
        // a file that sets them is followed
        SettingsBackup.restore(file("""{"incognito_force": false, "learn_personal": true}"""), raw, layouts)
        assertFalse(prefs.incognitoForce)
        assertTrue(prefs.learnPersonal)
    }

    @Test fun recordingSwipesIsNeverTurnedOnByARestore() {
        assertEquals(setOf(K.SWIPE_RECORD), SettingsBackup.NEVER_RESTORED_ON)
        assertFalse(prefs.swipeRecord)
        val r = SettingsBackup.restore(file("""{"swipe_record": true, "key_sound": true}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(applied = 1, skipped = 1), r)
        assertFalse(prefs.swipeRecord, "off stays off")
        assertTrue(prefs.sound)
        // on (turned on here) stays on with such a file; a file that has it off, or not at all, turns it off
        prefs.swipeRecord = true
        SettingsBackup.restore(file("""{"swipe_record": true}"""), raw, layouts)
        assertTrue(prefs.swipeRecord)
        SettingsBackup.restore(file("""{"swipe_record": false}"""), raw, layouts)
        assertFalse(prefs.swipeRecord)
        prefs.swipeRecord = true
        SettingsBackup.restore(file("""{"key_sound": true}"""), raw, layouts)
        assertFalse(prefs.swipeRecord)
    }

    @Test fun aFileNeverTurnsTheClipboardHistoryOn() {
        // on in a file (hand-made, or another phone's): not followed, and the switch stays as it is
        val r = SettingsBackup.restore(file("""{"clipboard_history": true, "key_label_size": 120}"""), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 1), r, "skipped")
        assertFalse(prefs.clipboardHistory)
        // on here: a save does not write it, a restore leaves it on, and a file may turn it off
        prefs.clipboardHistory = true
        assertFalse(JSONObject(SettingsBackup.save(raw)).getJSONObject("settings").has(K.CLIPBOARD_HISTORY))
        SettingsBackup.restore(file("""{"clipboard_history": true}"""), raw, layouts)
        assertTrue(prefs.clipboardHistory)
        SettingsBackup.restore(file("""{"clipboard_history": false}"""), raw, layouts)
        assertFalse(prefs.clipboardHistory)
    }

    @Test fun aDeeplyNestedFileIsNotReadAndChangesNothing() {
        prefs.sound = true
        val before = raw.all
        val n = SettingsBackup.MAX_BYTES - 100
        val arrays = "{\"format\":\"kaon-settings\",\"settings\":{\"key_sound\":" + "[".repeat(n)
        val objects = "{\"format\":\"kaon-settings\",\"settings\":{\"key_sound\":" + "{\"a\":".repeat(n / 5)
        // on a thread with a small stack, as a restore may run on
        var results = emptyList<SettingsBackup.Result>()
        val t = Thread(null, {
            results = listOf(arrays, objects).map { SettingsBackup.restore(ByteArrayInputStream(it.toByteArray()), raw, layouts) }
        }, "small", 256 * 1024)
        t.start()
        t.join()
        assertEquals(listOf(SettingsBackup.Result.NotSettings, SettingsBackup.Result.NotSettings), results)
        assertFalse(SettingsBackup.isSettings(arrays))
        assertEquals(before, raw.all)
        // brackets inside a string are text, not depth
        assertTrue(SettingsBackup.isSettings(file("""{"keyboard_theme": "[[[[[[{{{{{\"]]]"}""")))
        assertTrue(SettingsBackup.isSettings("""{'format':'kaon-settings','settings':{'keyboard_theme':'[[[[[[{{{{{'}}"""))
    }

    @Test fun aFileNestedDeeperThanASettingsFileIsRefusedBeforeItIsParsed() {
        // these parse as JSON (the parser takes ' as a quote too): without the depth check they would restore, and every
        // setting they do not name would go back to its default
        prefs.sound = true
        prefs.keyHeightPercent = 130
        val before = raw.all
        val deep = file("""{"key_sound": [[[[[[true]]]]]]}""")
        val hidden = file("""{"keyboard_theme": '"', "key_sound": [[[[[[true]]]]]]}""")
        for (text in listOf(deep, hidden)) {
            assertTrue(SettingsBackup.tooDeep(text), text)
            assertEquals(SettingsBackup.Result.NotSettings, SettingsBackup.restore(text, raw, layouts), text)
            assertEquals(before, raw.all)
        }
        // as deep as a settings file is fine
        assertFalse(SettingsBackup.tooDeep(file("""{"key_sound": true}""")))
    }

    @Test fun turningRememberTheLanguageOffForgetsTheAppsOnEveryPath() {
        val store = AppLanguages.from(context)
        // by a restored file
        prefs.rememberAppLanguage = true
        store.remember("com.example.chat", "de_qwertz")
        SettingsBackup.restore(file("""{"key_sound": true}"""), raw, layouts)
        AppLanguages.forgetIfOff(context, prefs)
        assertFalse(prefs.rememberAppLanguage)
        assertEquals(0, store.count())
        // a file that keeps it on keeps them
        SettingsBackup.restore(file("""{"remember_app_language": true}"""), raw, layouts)
        store.remember("com.example.chat", "de_qwertz")
        AppLanguages.forgetIfOff(context, prefs)
        assertEquals(1, store.count())
        // by resetting every setting
        prefs.resetAll()
        AppLanguages.forgetIfOff(context, prefs)
        assertEquals(0, store.count())
    }

    /** Where the floating keyboard is belongs to this phone's screen: never in a file, and a restore leaves it as it is. */
    @Test fun theFloatingKeyboardsPlaceIsNeitherSavedNorRestoredButTheSwitchIs() {
        assertEquals(setOf(K.FLOATING_PLACE, K.UI_LANGUAGE), SettingsBackup.NOT_SAVED)
        prefs.floatingKeyboard = true
        prefs.floatingPlace = "portrait=0.0000,0.0000,300.0,90"
        val json = JSONObject(SettingsBackup.save(raw))
        val saved = json.getJSONObject("settings")
        assertTrue(saved.getBoolean(K.FLOATING_KEYBOARD), "the switch is a setting like the others")
        assertTrue(!saved.has(K.FLOATING_PLACE), "the place is not saved")
        // a file that names a place (hand-made) does not set it, and one that does not name it does not clear it
        val r = SettingsBackup.restore(file("""{"floating_keyboard":false,"floating_place":"portrait=1,1,500,150"}""", version = 2), raw, layouts)
        assertEquals(SettingsBackup.Result.Restored(1, 1), r)
        assertEquals(false, prefs.floatingKeyboard)
        assertEquals("portrait=0.0000,0.0000,300.0,90", prefs.floatingPlace, "left as it was")
    }

    /** The app language names a translation downloaded on this phone (and Android keeps its own copy): never in a file. */
    @Test fun theAppLanguageIsNeitherSavedNorRestored() {
        prefs.uiLanguage = "es"
        val saved = JSONObject(SettingsBackup.save(raw)).getJSONObject("settings")
        assertTrue(!saved.has(K.UI_LANGUAGE), "the app language is not saved")
        SettingsBackup.restore(file("""{"ui_language":"de"}""", version = 2), raw, layouts)
        assertEquals("es", prefs.uiLanguage, "left as it was")
        prefs.uiLanguage = ""
    }
}
