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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithContentDescription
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
import io.github.namanwtf.kaon.ui.screens.ThemesScreen
import io.github.namanwtf.kaon.ui.state.PhotoImport
import io.github.namanwtf.kaon.ui.state.ThemeChoice
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The theme gallery on its own page (Settings, Appearance, All themes): a tile for every theme the phone can show, the one in
 * use marked, a tap that stores the choice at once (the keyboard follows through its preference listener, see
 * ThemeSwitchServiceTest) and changes nothing else (`dynamic_color` stays the user's own switch), the live preview pinned
 * above, the photo kept while browsing and deleted on leaving, and Appearance's short theme row.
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
        ThemeChoice.resetForTest()
    }

    private fun tile(id: String) = rule.onNodeWithTag(THEME_TILE_TAG + id).performScrollTo()

    private fun screen(spec: UiThemeSpec) = rule.setContent { KaonTheme(spec) { ThemesScreen(rememberPrefsModel(prefs)) {} } }

    private fun appearance(spec: UiThemeSpec, onOpenThemes: () -> Unit = {}) =
        rule.setContent { KaonTheme(spec) { AppearanceScreen(rememberPrefsModel(prefs), onOpenThemes) {} } }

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
    fun aTileSetsTheKeyboardThemeAndNothingElse() {
        screen(light)
        assertTrue(prefs.dynamicColor)
        tile(ThemeGallery.KAON).performClick()
        rule.waitForIdle()
        assertEquals(ThemeGallery.KAON, prefs.keyboardTheme)
        assertTrue(prefs.dynamicColor, "the Kaon tile leaves the settings app's colours alone")
        prefs.dynamicColor = false
        tile(ThemeGallery.MATERIAL_YOU).performClick()
        rule.waitForIdle()
        assertEquals(ThemeGallery.MATERIAL_YOU, prefs.keyboardTheme)
        assertFalse(prefs.dynamicColor, "the Wallpaper tile leaves the settings app's colours alone")
        tile(ThemeGallery.MATERIAL_YOU).assertIsSelected()
    }

    @Test
    fun aUserOf018KeepsTheSwitchThatPicksTheLook() {
        // never chose a theme: the switch moves the keyboard between Kaon and Material You, exactly as in 0.1.8
        appearance(light)
        rule.onNodeWithText("Use your wallpaper's colours instead of Kaon's blue and violet.").performScrollTo().assertExists()
        rule.onNodeWithText("Material You colours").performScrollTo().performClick()
        rule.waitForIdle()
        assertFalse(prefs.dynamicColor)
        assertEquals("", prefs.keyboardTheme, "nothing new is stored for them")
        rule.onNodeWithText("Kaon").assertExists()
    }

    @Test
    fun withAThemeChosenTheSwitchSaysItOnlyColoursTheSettings() {
        prefs.keyboardTheme = "sand"
        appearance(light)
        rule.onNodeWithText("Colours this settings app from your wallpaper. The keyboard keeps the theme you chose.").performScrollTo().assertExists()
        rule.onNodeWithText("Material You colours").performScrollTo().performClick()
        rule.waitForIdle()
        assertFalse(prefs.dynamicColor)
        assertEquals("sand", prefs.keyboardTheme, "the keyboard keeps its theme")
    }

    @Test
    fun appearanceShowsTheThemeInUseAFewToTryAndTheWayToAll() {
        prefs.dynamicColor = false
        var opened = 0
        appearance(dark) { opened++ }
        rule.onNodeWithText("Keyboard theme").performScrollTo().assertExists()
        // the theme in use, then the standard look and a few of other kinds
        tile(ThemeGallery.KAON).assertIsSelected()
        tile("aurora").performClick()
        rule.waitForIdle()
        assertEquals("aurora", prefs.keyboardTheme)
        rule.onNodeWithText("All themes").performScrollTo().performClick()
        assertEquals(1, opened)
        // the gallery itself is not on Appearance any more
        rule.onNodeWithTag(THEME_TILE_TAG + "linen").assertDoesNotExist()
        rule.onNodeWithText("Key borders").assertDoesNotExist()
    }

    @Test
    fun thePreviewStaysInViewWhileTheTilesScroll() {
        screen(dark)
        val preview = rule.onNodeWithContentDescription(context.getString(io.github.namanwtf.kaon.R.string.ui_preview_description))
        preview.assertIsDisplayed()
        tile("linen").performClick()
        rule.waitForIdle()
        assertEquals("linen", prefs.keyboardTheme)
        preview.assertIsDisplayed()
        rule.onNodeWithText("Your photo").performScrollTo()
        preview.assertIsDisplayed()
    }

    @Test
    fun theFamilyTitlesAreHeadings() {
        screen(light)
        for (name in listOf("Solid colours", "Soft gradients", "Nature and texture")) {
            rule.onNodeWithText(name).performScrollTo().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        }
    }

    private fun tileWidth(id: String): Float = tile(id).fetchSemanticsNode().boundsInRoot.width

    @Test
    fun everyFamilyHasAsManyTilesInARow() {
        screen(light)
        // Material You's three, Kaon's two and the solid colours: one tile width for all
        val widths = listOf(ThemeGallery.MATERIAL_YOU, ThemeGallery.KAON, "sage", "aurora", "black_outline", "dunes", ThemeGallery.PHOTO).associateWith { tileWidth(it) }
        val first = widths.values.first()
        for ((id, w) in widths) assertTrue(kotlin.math.abs(w - first) <= 1f, "$id is $w px wide, the others $first: $widths")
    }

    /** The short row's tiles on Appearance (the gallery is not on that page). */
    private fun quickTiles() = rule.onAllNodes(SemanticsMatcher("a theme tile") { n ->
        n.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith(THEME_TILE_TAG) == true
    }).fetchSemanticsNodes()

    @Test
    fun theShortRowNeverBreaksANameOnTheCoverScreen() {
        // the owner's cover screen (411 dp), with the longest name in use and marked: "Wallpaper" (Material You)
        appearance(light)
        tile(ThemeGallery.MATERIAL_YOU).assertIsSelected()
        val tiles = quickTiles()
        assertEquals(3, tiles.size, "three themes where four would leave too little room for a name")
        val heights = tiles.map { it.boundsInRoot.height }
        assertTrue(heights.all { kotlin.math.abs(it - heights.first()) <= 1f }, "every name on one line: $heights")
        assertEquals(3, io.github.namanwtf.kaon.ui.screens.quickCells(380.dp))
        assertEquals(4, io.github.namanwtf.kaon.ui.screens.quickCells(620.dp), "the inner screen has room for four")
        shot("appearance_cover_411dp")
    }

    private fun assertShortRowOnOneLine(count: Int) {
        tile(ThemeGallery.MATERIAL_YOU).assertIsSelected()
        val tiles = quickTiles()
        assertEquals(count, tiles.size)
        val heights = tiles.map { it.boundsInRoot.height }
        // a name on two lines would add a whole line (16 dp or more); a dp of rounding is not that
        val slack = with(rule.density) { 4.dp.toPx() }
        assertTrue(heights.all { kotlin.math.abs(it - heights.first()) <= slack }, "every name on one line: $heights")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun theShortRowNeverBreaksANameOnASmallPhone() {
        appearance(light)
        assertShortRowOnOneLine(3)
        shot("appearance_phone_360dp")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.3f)
    fun theShortRowNeverBreaksANameWithLargeText() {
        appearance(dark)
        assertShortRowOnOneLine(3)
        shot("appearance_320dp_large_text")
    }

    @Test
    @Config(qualifiers = "w673dp-h841dp-xxhdpi")
    fun theInnerScreenShowsFourThemesToTry() {
        appearance(light)
        assertShortRowOnOneLine(4)
        shot("appearance_inner_673dp")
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

    private fun storePhoto(): File {
        val file = PhotoThemeStore.file(context)
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3))
        return file
    }

    @Test
    fun thePhotoIsKeptWhileBrowsingAndDeletedOnLeavingWithAnotherTheme() {
        val file = storePhoto()
        prefs.keyboardTheme = ThemeGallery.PHOTO
        var onPages by androidx.compose.runtime.mutableStateOf(true)
        rule.setContent {
            KaonTheme(dark) {
                val model = rememberPrefsModel(prefs)
                io.github.namanwtf.kaon.ui.screens.ThemePhotoTidy(model, onPages)
                if (onPages) ThemesScreen(model) {}
            }
        }
        tile("graphite").performClick()
        rule.waitForIdle()
        assertTrue(file.exists(), "kept while the user looks around: going back to it costs nothing")
        tile(ThemeGallery.PHOTO).performClick()
        rule.waitForIdle()
        assertEquals(ThemeGallery.PHOTO, prefs.keyboardTheme)
        tile("rose").performClick()
        rule.waitForIdle()
        onPages = false
        rule.waitForIdle()
        assertFalse(file.exists(), "left with another theme chosen: nothing unused is kept")
        assertEquals("rose", prefs.keyboardTheme)
    }

    @Test
    fun leavingWithThePhotoInUseKeepsIt() {
        val file = storePhoto()
        prefs.keyboardTheme = ThemeGallery.PHOTO
        assertFalse(ThemeChoice.tidy(context, prefs))
        assertTrue(file.exists())
    }

    @Test
    fun thePhotoIsNotTidiedAwayWhileThePickerIsOpen() {
        val file = storePhoto()
        prefs.keyboardTheme = "sage"
        PhotoImport.picking = true
        try {
            assertFalse(ThemeChoice.tidy(context, prefs), "the settings are only behind the photo picker")
            assertTrue(file.exists())
        } finally {
            PhotoImport.picking = false
        }
        assertTrue(ThemeChoice.tidy(context, prefs))
        assertFalse(file.exists())
    }

    @Test
    fun removeDeletesThePhotoAndGoesBackToTheStandardLook() {
        val file = storePhoto()
        prefs.keyboardTheme = ThemeGallery.PHOTO
        ThemeChoice.removePhoto(context, prefs)
        assertFalse(file.exists())
        assertEquals("", prefs.keyboardTheme, "back to the look the other settings describe")

        // removing a photo that is not in use leaves the theme alone
        storePhoto()
        prefs.keyboardTheme = "rose"
        ThemeChoice.removePhoto(context, prefs)
        assertEquals("rose", prefs.keyboardTheme)
        assertFalse(file.exists())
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
            ThemeChoice.select(prefs, ThemeGallery.PHOTO)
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
