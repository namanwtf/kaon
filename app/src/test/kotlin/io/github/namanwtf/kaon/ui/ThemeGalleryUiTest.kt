package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AppearanceScreen
import io.github.namanwtf.kaon.ui.screens.THEME_TILE_TAG
import io.github.namanwtf.kaon.ui.screens.ThemeGallerySection
import io.github.namanwtf.kaon.ui.state.ThemeChoice
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The theme gallery in Settings, Appearance: a tile for every theme the phone can show, the one in use marked, a tap that
 * stores the choice at once (the keyboard follows through its preference listener, see ThemeSwitchServiceTest), and the
 * Material You switch and the Kaon / Material You tiles that keep `dynamic_color` meaning what it meant in 0.1.8.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ThemeGalleryUiTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: KaonPrefs
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val light = UiThemeSpec(dark = false, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        PhotoThemeStore.remove(context)
        prefs = KaonPrefs.from(context)
    }

    private fun tile(id: String) = rule.onNodeWithTag(THEME_TILE_TAG + id).performScrollTo()

    private fun screen(spec: UiThemeSpec) = rule.setContent { KaonTheme(spec) { AppearanceScreen(rememberPrefsModel(prefs)) {} } }

    @Test
    fun aNewUserOnAndroid12SeesMaterialYouMarkedAsIn018() {
        // dynamic_color is on by default, as it was: the gallery shows that look as the Material You tile
        screen(light)
        tile(ThemeGallery.MATERIAL_YOU).assertIsSelected()
        tile(ThemeGallery.KAON).assertIsNotSelected()
        assertEquals("", prefs.keyboardTheme, "looking stores nothing")
    }

    @Test
    fun everyThemeHasATileAndTheLookInUseIsMarked() {
        prefs.dynamicColor = false
        screen(light)
        // Android 12+ (this test runs on 15): Material You is there; without a photo the photo tile adds one
        for (g in ThemeGallery.all) tile(g.id).assertExists(g.id)
        tile(ThemeGallery.KAON).assertIsSelected()
        for (g in ThemeGallery.all.filter { it.id != ThemeGallery.KAON && it.id != ThemeGallery.PHOTO }) tile(g.id).assertIsNotSelected()
        tile(ThemeGallery.PHOTO).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        // each family has its heading
        for (name in listOf("Solid colours", "Soft gradients", "Black", "Nature and texture", "Your own photo")) {
            rule.onNodeWithText(name).performScrollTo().assertExists(name)
        }
        // a tile reads its name and whether it follows light and dark
        tile("sage").assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Sage, Light and dark")))
        tile(ThemeGallery.KAON).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Kaon, Light and dark, in use")))
    }

    @Test
    fun aTapUsesTheThemeAtOnceAndMovesTheMark() {
        screen(dark)
        tile("aurora").performClick()
        rule.waitForIdle()
        assertEquals("aurora", prefs.keyboardTheme)
        tile("aurora").assertIsSelected()
        tile(ThemeGallery.KAON).assertIsNotSelected()
        tile("high_contrast").performClick()
        rule.waitForIdle()
        assertEquals("high_contrast", prefs.keyboardTheme)
        tile("high_contrast").assertIsSelected()
        tile("aurora").assertIsNotSelected()
    }

    @Test
    fun theKaonAndMaterialYouTilesAndTheSwitchStayInStep() {
        screen(light)
        tile(ThemeGallery.MATERIAL_YOU).performClick()
        rule.waitForIdle()
        assertTrue(prefs.dynamicColor, "Material You is what the switch meant in 0.1.8")
        assertEquals(ThemeGallery.MATERIAL_YOU, prefs.keyboardTheme)
        // the switch back off: the keyboard returns to Kaon's own look, as in 0.1.8
        rule.onNodeWithText("Material You colours").performScrollTo().performClick()
        rule.waitForIdle()
        assertFalse(prefs.dynamicColor)
        assertEquals("", prefs.keyboardTheme)
        tile(ThemeGallery.KAON).assertIsSelected()
        tile(ThemeGallery.MATERIAL_YOU).assertIsNotSelected()
        // a gallery theme other than those two is kept when the switch moves
        tile("sand").performClick()
        rule.onNodeWithText("Material You colours").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("sand", prefs.keyboardTheme)
        tile("sand").assertIsSelected()
    }

    @Test
    fun aChoiceMadeElsewhereShowsInTheGallery() {
        screen(dark)
        prefs.keyboardTheme = "tide"
        rule.waitForIdle()
        tile("tide").assertIsSelected()
        prefs.themeMode = ThemeMode.LIGHT
        rule.waitForIdle()
        tile("tide").assertIsSelected()
    }

    @Test
    fun choosingAnotherThemeOrRemoveDeletesThePhoto() {
        val file = PhotoThemeStore.file(context)
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3))
        prefs.keyboardTheme = ThemeGallery.PHOTO
        ThemeChoice.select(context, prefs, "graphite")
        assertFalse(file.exists(), "a photo that is not in use is not kept")
        assertEquals("graphite", prefs.keyboardTheme)

        file.writeBytes(byteArrayOf(1, 2, 3))
        prefs.keyboardTheme = ThemeGallery.PHOTO
        ThemeChoice.removePhoto(context, prefs)
        assertFalse(file.exists())
        assertEquals("", prefs.keyboardTheme, "back to the look the other settings describe")

        // removing a photo that is not in use leaves the theme alone
        prefs.keyboardTheme = "rose"
        ThemeChoice.removePhoto(context, prefs)
        assertEquals("rose", prefs.keyboardTheme)
    }

    @Test
    fun pickingTheSamePhotoThemeAgainTellsTheListeners() {
        prefs.keyboardTheme = ThemeGallery.PHOTO
        val seen = mutableListOf<String>()
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == KaonPrefs.Keys.KEYBOARD_THEME) seen += p.getString(key, null).orEmpty()
        }
        val sp = context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE)
        sp.registerOnSharedPreferenceChangeListener(l)
        try {
            ThemeChoice.select(context, prefs, ThemeGallery.PHOTO)
        } finally {
            sp.unregisterOnSharedPreferenceChangeListener(l)
        }
        assertEquals(listOf("", ThemeGallery.PHOTO), seen)
    }

    @Test
    fun theKeyOptionsAreOnTheScreenAndStored() {
        screen(light)
        rule.onNodeWithText("Key borders").performScrollTo().performClick()
        rule.onNodeWithText("Round").performScrollTo().performClick()
        rule.onNodeWithText("Wide").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(prefs.keyBorders)
        assertEquals("round", prefs.keyCorners)
        assertEquals("wide", prefs.keyGap)
    }

    // ---- how it looks: the whole gallery, light and dark (written out for review when KAON_SCREENSHOTS is set) ----

    private fun gallery(spec: UiThemeSpec, mode: ThemeMode) {
        prefs.themeMode = mode
        rule.setContent {
            KaonTheme(spec) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.padding(16.dp)) { ThemeGallerySection(rememberPrefsModel(prefs)) {} }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue(bmp.width > 0 && bmp.height > 0)
        val dir = System.getenv("KAON_SCREENSHOTS") ?: return
        File(dir).mkdirs()
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w411dp-h2600dp-xxhdpi")
    fun theGalleryDrawsInALightSettingsApp() {
        prefs.dynamicColor = false
        gallery(light, ThemeMode.LIGHT)
        rule.onNodeWithTag(THEME_TILE_TAG + ThemeGallery.KAON).assertIsSelected()
        shot("gallery_light")
    }

    @Test
    @Config(qualifiers = "w411dp-h2600dp-xxhdpi")
    fun theGalleryDrawsInADarkSettingsApp() {
        prefs.keyboardTheme = "dunes"
        gallery(dark, ThemeMode.DARK)
        rule.onNodeWithTag(THEME_TILE_TAG + "dunes").assertIsSelected()
        shot("gallery_dark")
    }

    @Test
    @Config(qualifiers = "w673dp-h2000dp-xxhdpi")
    fun theInnerScreenOfAFoldableShowsMoreColumns() {
        gallery(dark, ThemeMode.DARK)
        // four tiles of the solid family share a row: their tops line up
        val tops = listOf("graphite", "sage", "rose", "sand").map { rule.onNodeWithTag(THEME_TILE_TAG + it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(1, tops.toSet().size, "one row of four: $tops")
        shot("gallery_wide")
    }
}
