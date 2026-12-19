package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutStore
import io.github.namanwtf.kaon.keyboard.custom.DraftKind
import io.github.namanwtf.kaon.keyboard.custom.LayoutDraft
import io.github.namanwtf.kaon.keyboard.custom.LayoutLimits
import io.github.namanwtf.kaon.keyboard.custom.LayoutRules
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.CustomLayoutsScreen
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.layoutFileName
import io.github.namanwtf.kaon.ui.screens.newName
import io.github.namanwtf.kaon.ui.screens.widthStep
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchEnv
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings, Languages, Your own layouts: registered for search, linked from Languages; a new layout is a copy of a built-in one,
 * a broken one cannot be saved, a saved one is listed and offered in Languages like any layout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CustomLayoutsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val theme = UiThemeSpec(dark = false, dynamic = false, amoled = false)
    private fun s(id: Int, vararg args: Any) = context.getString(id, *args)

    @Before
    fun setUp() {
        File(context.filesDir, CustomLayoutStore.DIR).deleteRecursively()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        File(context.filesDir, CustomLayoutStore.DIR).deleteRecursively()
    }

    @Test
    fun theEditorIsRegisteredAndFoundByWhatPeopleCallIt() {
        val page = assertNotNull(SettingsRegistry.byId("page.custom_layouts"))
        assertEquals(Route.CUSTOM_LAYOUTS, page.route)
        assertEquals(SettingEntry.Kind.PAGE, page.kind)
        for (id in listOf("layouteditor.new", "layouteditor.import")) {
            val e = assertNotNull(SettingsRegistry.byId(id), id)
            assertEquals(Route.CUSTOM_LAYOUTS, e.route)
            assertEquals(SettingEntry.Kind.ACTION, e.kind)
            assertEquals(null, e.prefKey, "no preference: the layouts are files")
        }
        val index = SearchIndexSource.buildIndex(SettingsRegistry.entries, { context.getString(it) }, SearchEnv(35, true, context), emptyList())
        for (q in listOf("layout editor", "custom layout", "remap keys", "import layout")) {
            assertTrue(index.search(q).take(3).any { it.item.route == Route.CUSTOM_LAYOUTS }, "'$q' finds the layout editor")
        }
    }

    @Test
    fun languagesLinksToTheEditorAndOffersASavedLayoutLikeAnyOther() {
        val text = AssetLayoutSource(context.assets).read("de_qwertz")!!
        val id = CustomLayoutStore.of(context)!!.save(LayoutDraft.copyOf("de_qwertz", text, "Mein Deutsch"))!!
        val prefs = KaonPrefs.from(context)
        var opened = 0
        rule.setContent { KaonTheme(theme) { LanguagesScreen(rememberPrefsModel(prefs), onOpenCustomLayouts = { opened++ }) {} } }
        rule.waitForIdle()
        rule.onNodeWithText(s(R.string.ui_cl_title)).performScrollTo().performClick()
        assertEquals(1, opened)
        rule.onNodeWithText("Mein Deutsch").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("en_qwerty", id), prefs.enabledLayouts, "switched on like a built-in layout")
    }

    @Test
    fun aNewLayoutIsACopyABrokenOneCannotBeSavedAndASavedOneIsListed() {
        val prefs = KaonPrefs.from(context)
        rule.setContent { KaonTheme(theme) { CustomLayoutsScreen(rememberPrefsModel(prefs)) {} } }
        rule.waitForIdle()
        rule.onNodeWithText(s(R.string.ui_cl_intro)).assertExists()
        rule.onNodeWithText(s(R.string.ui_cl_new)).performClick()
        // the built-in layouts are read off the main thread
        val english = hasText("English (QWERTY)") and hasAnyAncestor(isDialog())
        rule.waitUntil(10_000) { rule.onAllNodes(english).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(english).performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText(s(R.string.ui_own_save)).fetchSemanticsNodes().isNotEmpty() }
        val save = rule.onNodeWithText(s(R.string.ui_own_save))
        save.performScrollTo().assertIsEnabled()
        val name = rule.onNode(hasSetTextAction() and hasText(s(R.string.ui_cl_name)))
        assertEquals("English (Custom)", name.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
        // no name: refused
        name.performTextReplacement(" ")
        rule.waitForIdle()
        rule.onNodeWithText(s(R.string.ui_own_save)).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText(s(R.string.ui_cl_p_name, LayoutLimits.MAX_NAME_LENGTH), substring = true).assertExists()
        name.performTextReplacement("My English")
        rule.waitForIdle()
        rule.onNodeWithText(s(R.string.ui_own_save)).performScrollTo().assertIsEnabled().performClick()
        // a second tap while the first is saving makes no second copy
        runCatching { rule.onNodeWithText(s(R.string.ui_own_save)).performClick() }
        // the file is written off the main thread
        rule.waitUntil(10_000) { rule.onAllNodesWithText(s(R.string.ui_own_saved, "My English"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("English (QWERTY)").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("My English").assertExists()
        val saved = CustomLayoutStore.of(context)!!.list()
        assertEquals(listOf("en_qwerty_custom1"), saved.map { it.first })
        assertEquals("My English", saved.single().second.name)
    }

    @Test
    fun namesFilesAndWidths() {
        val named = { l: String -> "$l (Custom)" }
        assertEquals("English (Custom)", newName("English", emptySet(), named))
        assertEquals("English (Custom) 2", newName("English", setOf("English (Custom)"), named))
        assertEquals("English (Custom) 3", newName("English", setOf("English (Custom)", "English (Custom) 2"), named))
        assertEquals("My English.txt", layoutFileName("My English"))
        assertEquals("a b c.txt", layoutFileName("a/b:c"))
        assertEquals("layout.txt", layoutFileName("///"))
        assertEquals(1.25f, widthStep(1f, 0.25f, 0.5f, 3f))
        assertEquals(0.5f, widthStep(0.5f, -0.25f, 0.5f, 3f))
        assertEquals(3f, widthStep(3f, 0.25f, 0.5f, 3f))
        assertEquals(1.5f, widthStep(1.4f, 0.25f, 0.5f, 3f), "to the next step")
        val (gapMin, gapMax) = LayoutRules.widthRange(DraftKind.GAP)
        assertEquals(LayoutLimits.MIN_GAP, widthStep(0.25f, -0.25f, gapMin, gapMax), "a gap narrows to the rules' least")
    }
}
