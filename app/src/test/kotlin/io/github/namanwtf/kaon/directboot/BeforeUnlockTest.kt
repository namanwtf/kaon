package io.github.namanwtf.kaon.directboot

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The copy of the look and layout settings in device-protected storage ([BeforeUnlock]): exactly those settings, nothing of what
 * is typed or learned, kept in line whenever a setting changes, only the switch when it is off, and never written before the unlock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BeforeUnlockTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val K = KaonPrefs.Keys
    private val strictBefore = AppStorage.strict

    private val settingsFile get() = app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
    private val copy get() = AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME)
    private val note get() = app.getSharedPreferences(BeforeUnlock.LAYOUT_FILE, Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        AppStorage.strict = true
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        settingsFile.edit().clear().commit()
        copy.edit().clear().commit()
        note.edit().clear().commit()
    }

    @After
    fun tearDown() {
        locked(false)
        AppStorage.strict = strictBefore
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
    }

    private fun locked(on: Boolean) {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(!on)
        AppStorage.resetForTests()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Every key a user may have set that has nothing to do with the keyboard's look and layout. */
    private val notCopied: List<String> get() = K.ALL - BeforeUnlock.COPIED.toSet() - K.WORK_BEFORE_UNLOCK

    @Test
    fun onlyTheLookAndLayoutAreCopiedNothingElseTheUserSet() {
        val p = KaonPrefs.from(app)
        // the user's look and layout
        p.enabledLayouts = listOf("de_qwertz", "en_qwerty")
        p.currentLayout = "de_qwertz"
        p.keyHeightPercent = 120
        p.keyLabelSize = KaonPrefs.MIN_LABEL_SIZE
        p.themeMode = ThemeMode.DARK
        p.keyboardTheme = "sage"
        p.numberRow = true
        p.oneHanded = true
        p.splitKeyboard = "off"
        // and everything else: learning, privacy, typing, gestures, voice
        p.incognitoForce = false
        p.learnPersonal = true
        p.clipboardSuggest = true
        p.textShortcuts = true
        p.autoCorrect = false
        p.swipeTyping = true
        p.voiceKey = true
        p.rememberAppLanguage = true
        // how the keys feel and sound, and the long-press delay: copied too (nothing of what is typed)
        p.haptics = false
        p.soundVolume = 80
        p.longPressDelayMs = 500
        idle()
        val stored = copy.all
        assertEquals("de_qwertz,en_qwerty", stored[K.ENABLED_LAYOUTS])
        assertEquals("de_qwertz", stored[K.CURRENT_LAYOUT])
        assertEquals(120, stored[K.KEY_HEIGHT_PERCENT])
        assertEquals(KaonPrefs.MIN_LABEL_SIZE, stored[K.KEY_LABEL_SIZE])
        assertEquals("dark", stored[K.THEME_MODE])
        assertEquals("sage", stored[K.KEYBOARD_THEME])
        assertEquals(true, stored[K.NUMBER_ROW])
        assertEquals(true, stored[K.ONE_HANDED])
        assertEquals("off", stored[K.SPLIT_KEYBOARD])
        assertEquals(true, stored[K.WORK_BEFORE_UNLOCK])
        assertEquals(false, stored[K.HAPTICS])
        assertEquals(80, stored[K.SOUND_VOLUME])
        assertEquals(500, stored[K.LONG_PRESS_DELAY_MS])
        for (key in stored.keys) assertTrue(key in BeforeUnlock.COPIED || key == K.WORK_BEFORE_UNLOCK, "'$key' must not be in the copy")
        for (key in notCopied) assertFalse(key in stored, "'$key' must not be in the copy")
        // a setting left at its default is not written there either
        assertFalse(K.KEY_BORDERS in stored)
    }

    @Test
    fun theListHoldsNothingAboutLearningPrivacyOrWhatIsTyped() {
        val never = listOf(
            K.INCOGNITO_FORCE, K.LEARN_TOUCH, K.LEARN_NAMES, K.LEARN_PERSONAL, K.LEARN_CORRECTIONS, K.CLIPBOARD_SUGGEST, K.CLIPBOARD_HISTORY, K.CLIPBOARD_HISTORY_KEEP, K.TEXT_SHORTCUTS,
            K.SHORTCUTS_ON_SPACE, K.INLINE_AUTOFILL, K.REMEMBER_APP_LANGUAGE, K.VOICE_KEY, K.VOICE_USE_ADDON, K.SWIPE_TYPING,
            K.SUGGESTIONS, K.AUTO_CORRECT, K.TOOLBAR_ITEMS, K.PHOTO_DIM, K.PHOTO_BLUR,
        )
        for (key in never) assertFalse(key in BeforeUnlock.COPIED, key)
        for (key in BeforeUnlock.COPIED) assertTrue(key in K.ALL, "'$key' is not a setting")
        assertEquals(BeforeUnlock.COPIED.size, BeforeUnlock.COPIED.toSet().size)
    }

    @Test
    fun theEmulatorCheckKnowsTheSameList() {
        // tools/ci/direct_boot_e2e.sh fails when the copy on a real (emulated) phone holds any key not in its list
        val script = io.github.namanwtf.kaon.ui.repoFile("tools/ci/direct_boot_e2e.sh").readText()
        val listed = Regex("""(?m)^allowed=" ([a-z_ ]+) "$""").find(script)!!.groupValues[1].split(' ').toSet()
        assertEquals((BeforeUnlock.COPIED + K.WORK_BEFORE_UNLOCK).toSet(), listed)
    }

    @Test
    fun thePhotoThemeIsNeitherCopiedNorNamed() {
        val p = KaonPrefs.from(app)
        p.keyboardTheme = ThemeGallery.PHOTO
        p.photoDim = 60
        idle()
        assertFalse(K.KEYBOARD_THEME in copy.all, "not even the name: the keyboard has its default look before the unlock")
        assertFalse(K.PHOTO_DIM in copy.all)
        p.keyboardTheme = "sage"
        idle()
        assertEquals("sage", copy.getString(K.KEYBOARD_THEME, null))
    }

    @Test
    fun theCopyFollowsEveryChangeAndAReset() {
        val p = KaonPrefs.from(app)
        p.keyHeightPercent = 130
        idle()
        assertEquals(130, copy.getInt(K.KEY_HEIGHT_PERCENT, -1))
        p.keyHeightPercent = 90
        idle()
        assertEquals(90, copy.getInt(K.KEY_HEIGHT_PERCENT, -1))
        // a change made by another wrapper of the same file (the settings screens) is followed too
        KaonPrefs(settingsFile).themeMode = ThemeMode.LIGHT
        idle()
        assertEquals("light", copy.getString(K.THEME_MODE, null))
        p.resetAll()
        idle()
        assertEquals(mapOf<String, Any>(K.WORK_BEFORE_UNLOCK to true), copy.all, "back to the defaults: nothing copied")
    }

    @Test
    fun aLanguageTheKeyboardOpensByItselfForAnAppIsNotCopied() {
        val p = KaonPrefs.from(app)
        p.enabledLayouts = listOf("en_qwerty", "de_qwertz", "fr_azerty")
        p.currentLayout = "de_qwertz"
        idle()
        assertEquals("de_qwertz", copy.getString(K.CURRENT_LAYOUT, null))
        // "Remember the language for each app": the keyboard opens French in an app by itself
        BeforeUnlock.automatic { p.currentLayout = "fr_azerty" }
        idle()
        assertEquals("de_qwertz", copy.getString(K.CURRENT_LAYOUT, null), "the user's own choice stays the language before the unlock")
        // another setting changes meanwhile: copied, and the language still is the user's
        p.keyHeightPercent = 115
        idle()
        assertEquals(115, copy.getInt(K.KEY_HEIGHT_PERCENT, -1))
        assertEquals("de_qwertz", copy.getString(K.CURRENT_LAYOUT, null))
        // the process starts again (nothing in memory): the note in normal storage still tells the user's language apart
        assertEquals(mapOf(BeforeUnlock.CHOSEN_LAYOUT to "de_qwertz", BeforeUnlock.AUTOMATIC_LAYOUT to "fr_azerty"), note.all)
        BeforeUnlock.resetForTests()
        val again = KaonPrefs.from(app)
        again.keyHeightPercent = 118
        idle()
        assertEquals(118, copy.getInt(K.KEY_HEIGHT_PERCENT, -1))
        assertEquals("de_qwertz", copy.getString(K.CURRENT_LAYOUT, null), "also after the process started again")
        // the note is no setting: never in the copy, and only layout ids
        assertFalse(BeforeUnlock.CHOSEN_LAYOUT in copy.all || BeforeUnlock.AUTOMATIC_LAYOUT in copy.all)
        // the user switches language: that is copied
        again.currentLayout = "en_qwerty"
        idle()
        assertEquals("en_qwerty", copy.getString(K.CURRENT_LAYOUT, null))
        assertEquals(mapOf(BeforeUnlock.CHOSEN_LAYOUT to "en_qwerty"), note.all)
        // and an automatic switch when nothing was copied yet leaves the language out (the default before the unlock)
        again.resetAll()
        idle()
        BeforeUnlock.automatic { again.currentLayout = "fr_azerty" }
        again.keyHeightPercent = 120
        idle()
        assertFalse(K.CURRENT_LAYOUT in copy.all)
    }

    @Test
    fun theFirstOpeningAfterAnUnlockWritesTheCopy() {
        // settings of before this version (or changed while nothing followed them): copied when the settings are next opened
        settingsFile.edit().putInt(K.KEY_HEIGHT_PERCENT, 140).putBoolean(K.LEARN_PERSONAL, false).commit()
        assertFalse(K.KEY_HEIGHT_PERCENT in copy.all)
        KaonPrefs.from(app)
        assertEquals(140, copy.getInt(K.KEY_HEIGHT_PERCENT, -1))
        assertFalse(K.LEARN_PERSONAL in copy.all)
    }

    @Test
    fun offKeepsOnlyTheSwitchAndDeletesTheCopy() {
        val p = KaonPrefs.from(app)
        p.keyHeightPercent = 130
        p.enabledLayouts = listOf("fr_azerty")
        idle()
        assertTrue(copy.all.size > 1)
        p.workBeforeUnlock = false
        idle()
        assertEquals(mapOf<String, Any>(K.WORK_BEFORE_UNLOCK to false), copy.all, "only the switch, off, which must be readable before the unlock")
        assertFalse(BeforeUnlock.allowed(app))
        // the keyboard's settings before the unlock are then every default
        val before = KaonPrefs(BeforeUnlock.settingsBeforeUnlock(app, withCopy = BeforeUnlock.allowed(app)))
        assertEquals(KaonPrefs.Defaults.KEY_HEIGHT_PERCENT, before.keyHeightPercent)
        assertEquals(listOf(KaonPrefs.Defaults.ENABLED_LAYOUTS), before.enabledLayouts)
        p.workBeforeUnlock = true
        idle()
        assertTrue(BeforeUnlock.allowed(app))
        assertEquals(130, copy.getInt(K.KEY_HEIGHT_PERCENT, -1), "on again: copied again")
    }

    @Test
    fun withNoCopyYetTheKeyboardMayWorkWithItsDefaults() {
        assertTrue(BeforeUnlock.allowed(app), "on by default, also before the first copy (an update installed before a restart)")
        val before = KaonPrefs(BeforeUnlock.settingsBeforeUnlock(app, withCopy = true))
        assertEquals(KaonPrefs.Defaults.CURRENT_LAYOUT, before.currentLayout)
    }

    @Test
    fun beforeTheUnlockTheSettingsAreTheCopyInMemoryWithLearningAndTheRestOff() {
        val p = KaonPrefs.from(app)
        p.enabledLayouts = listOf("de_qwertz")
        p.currentLayout = "de_qwertz"
        p.keyHeightPercent = 125
        p.incognitoForce = false
        p.voiceKey = true
        idle()
        val copied = copy.all
        locked(true)
        val before = KaonPrefs(BeforeUnlock.settingsBeforeUnlock(app, withCopy = true))
        assertEquals(listOf("de_qwertz"), before.enabledLayouts)
        assertEquals("de_qwertz", before.currentLayout)
        assertEquals(125, before.keyHeightPercent)
        for ((key, value) in BeforeUnlock.FORCED) assertEquals(value, before.prefsValue(key), key)
        assertTrue(before.incognitoForce, "everything typed before the unlock is incognito")
        assertFalse(before.voiceKey)
        assertFalse(before.clipboardSuggest)
        assertFalse(before.learnPersonal)
        // what the keyboard changes in them (the open language) stays in memory
        before.currentLayout = "en_qwerty"
        idle()
        assertEquals(copied, copy.all, "nothing is written before the unlock")
        assertEquals(emptyList(), AppStorage.lockedAccesses, "and nothing of the credential-encrypted storage is opened")
    }

    @Test
    fun nothingIsWrittenToTheCopyBeforeTheUnlock() {
        val p = KaonPrefs.from(app)
        p.keyHeightPercent = 130
        idle()
        val copied = copy.all
        locked(true)
        // a release build gets a file in memory for the settings: the copy is not made from it (it would be all defaults)
        AppStorage.strict = false
        BeforeUnlock.resetForTests()
        KaonPrefs.from(app).keyHeightPercent = 60
        idle()
        assertEquals(copied, copy.all)
    }

    private fun KaonPrefs.prefsValue(key: String): Any? = when (key) {
        K.INCOGNITO_FORCE -> incognitoForce
        K.LEARN_TOUCH -> learnTouch
        K.LEARN_NAMES -> learnNames
        K.LEARN_CORRECTIONS -> learnCorrections
        K.LEARN_PERSONAL -> learnPersonal
        K.TEXT_SHORTCUTS -> textShortcuts
        K.CLIPBOARD_SUGGEST -> clipboardSuggest
        K.INLINE_AUTOFILL -> inlineAutofill
        K.REMEMBER_APP_LANGUAGE -> rememberAppLanguage
        K.VOICE_KEY -> voiceKey
        K.SWIPE_TYPING -> swipeTyping
        K.SWIPE_CONTEXT -> swipeContext
        K.COMMA_SETTINGS -> commaSettings
        K.TOOLBAR_BUTTON -> toolbarButton
        else -> error("no property for $key")
    }
}
