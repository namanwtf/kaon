package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.ThemePhotoTidy
import io.github.namanwtf.kaon.ui.state.ThemeChoice
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When the photo the user is not using is deleted: on going from Appearance or Themes to another settings page, and at the
 * next fresh start of the settings app. Never on leaving the app (the user may be trying another theme in a chat), never on
 * a recreation, never while another settings window still shows the theme pages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoTidyTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        PhotoThemeStore.remove(context)
        prefs = KaonPrefs.from(context)
        ThemeChoice.resetForTest()
    }

    private fun storePhoto(): File {
        val file = PhotoThemeStore.file(context)
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3))
        return file
    }

    @Test
    fun leavingTheAppToTryAnotherThemeInAChatKeepsThePhoto() {
        val file = storePhoto()
        prefs.keyboardTheme = "rose" // the user picked a photo, then tapped another tile to try it
        rule.setContent { ThemePhotoTidy(rememberPrefsModel(prefs), onThemePages = true) }
        rule.waitForIdle()
        // the user switches to a chat: the settings stop, and come back later
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()
        assertTrue(file.exists(), "the settings were only left, not the theme pages")
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertTrue(file.exists())
    }

    @Test
    fun aScreenRecreatedOnAnotherPageTidiesNothing() {
        // the app started earlier in this process (its fresh-start tidy is done)
        assertFalse(ThemeChoice.atColdStart(context, prefs, onThemePages = false))
        val file = storePhoto()
        prefs.keyboardTheme = "rose"
        // a window composed (or recreated by a fold) on the home page: no leaving happened
        rule.setContent { ThemePhotoTidy(rememberPrefsModel(prefs), onThemePages = false) }
        rule.waitForIdle()
        assertTrue(file.exists())
    }

    @Test
    fun theNextFreshStartOfTheSettingsDeletesAPhotoLeftUnused() {
        val file = storePhoto()
        prefs.keyboardTheme = "rose"
        rule.setContent { ThemePhotoTidy(rememberPrefsModel(prefs), onThemePages = false) }
        rule.waitForIdle()
        assertFalse(file.exists(), "left unused last time: deleted once the app starts again")
    }

    @Test
    fun aFreshStartOnTheThemePagesKeepsItUntilTheyAreLeft() {
        val file = storePhoto()
        prefs.keyboardTheme = "rose"
        var onPages by mutableStateOf(true)
        rule.setContent { ThemePhotoTidy(rememberPrefsModel(prefs), onPages) }
        rule.waitForIdle()
        assertTrue(file.exists(), "the user may still be trying it")
        onPages = false
        rule.waitForIdle()
        assertFalse(file.exists())
    }

    @Test
    fun anotherSettingsWindowStillOnTheThemesKeepsThePhoto() {
        val file = storePhoto()
        prefs.keyboardTheme = "rose"
        var bOnPages by mutableStateOf(true)
        var aOnPages by mutableStateOf(true)
        rule.setContent {
            val model = rememberPrefsModel(prefs)
            ThemePhotoTidy(model, aOnPages) // window A: the user is trying themes there
            ThemePhotoTidy(model, bOnPages) // window B
        }
        rule.waitForIdle()
        bOnPages = false
        rule.waitForIdle()
        assertTrue(file.exists(), "window A still shows the themes")
        aOnPages = false
        rule.waitForIdle()
        assertFalse(file.exists(), "both have left them")
    }

    @Test
    fun leavingWithThePhotoInUseKeepsIt() {
        val file = storePhoto()
        prefs.keyboardTheme = ThemeGallery.PHOTO
        var onPages by mutableStateOf(true)
        rule.setContent { ThemePhotoTidy(rememberPrefsModel(prefs), onPages) }
        rule.waitForIdle()
        onPages = false
        rule.waitForIdle()
        assertTrue(file.exists())
    }
}
