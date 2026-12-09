package io.github.namanwtf.kaon.ui

import android.content.Context
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.KaonInputMethodService
import io.github.namanwtf.kaon.ime.autofill.AutofillChipRow
import io.github.namanwtf.kaon.ime.autofill.InlineAutofill
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.TypingScreen
import io.github.namanwtf.kaon.ui.state.SearchEnv
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A build with the autofill chips switched off (R.bool.kaon_inline_autofill false, as in Kaon 0.1.18 to 0.1.24): Android is told
 * the keyboard does not show chips, so the autofill service's own list is exactly as before, and the setting is not offered.
 * The chips now ship (the bool is true), so this test is skipped; it applies again to a build that sets the bool false.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AutofillChipsOffTest {
    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        assumeFalse(app.resources.getBoolean(R.bool.kaon_inline_autofill))
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun androidIsToldNoAndTheSettingIsNotOffered() {
        // what Android reads (InputMethodInfo: obtainAttributes, then getBoolean, which resolves the @bool reference)
        val parser = app.resources.getXml(R.xml.method)
        while (parser.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
        val a = app.resources.obtainAttributes(android.util.Xml.asAttributeSet(parser), intArrayOf(android.R.attr.supportsInlineSuggestions))
        assertFalse(a.getBoolean(0, true), "method.xml declares no chips")
        a.recycle()
        assertFalse(InlineAutofill.declared(app))

        // the keyboard: no request, no answer taken, no chip row on the bar, even with the (hidden) setting on
        val prefs = KaonPrefs.from(app)
        assertTrue(prefs.inlineAutofill, "the setting keeps its default for when the chips ship")
        val service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        val root = service.onCreateInputView() as ViewGroup
        assertNull(service.onCreateInlineSuggestionsRequest(android.os.Bundle()))
        assertTrue((0 until root.childCount).none { root.getChildAt(it) is AutofillChipRow }, "no chip row")

        // the settings: no row on the typing page, nothing found by search
        rule.setContent { KaonTheme(UiThemeSpec(dark = false, dynamic = false, amoled = false)) { TypingScreen(rememberPrefsModel(prefs)) {} } }
        rule.onNodeWithText(app.getString(R.string.ui_inline_autofill)).assertDoesNotExist()
        val entry = SettingsRegistry.entries.single { it.id == "typing.inline_autofill" }
        assertFalse(entry.available(SearchEnv(35, false, app)))
        assertFalse(entry.available(SearchEnv(35, false)), "without a context the bool cannot be read: not offered")
        val index = SearchIndexSource.buildIndex(SettingsRegistry.entries, { app.getString(it) }, SearchEnv(35, false, app), emptyList())
        assertTrue(index.search("autofill").none { it.item.id == "typing.inline_autofill" })
    }
}
