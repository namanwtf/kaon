package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.langpacks.UiResources
import io.github.namanwtf.kaon.langpacks.UiTable
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.HomeScreen
import io.github.namanwtf.kaon.ui.screens.HomeTranslationOffer
import io.github.namanwtf.kaon.ui.screens.LanguagesScreen
import io.github.namanwtf.kaon.ui.screens.TranslatedDirection
import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Kaon's screens with a translation (docs/TRANSLATIONS.md): drawn in its language, mirrored for Arabic, English for whatever
 * the table lacks, and exactly as before without one. Set `KAON_SCREENSHOTS` to a directory to also write PNGs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class TranslatedScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        prefs = KaonPrefs.from(context)
        prefs.resetAll()
    }

    private fun table(id: String, tag: String = id): UiTable {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "tools/i18n").isDirectory) dir = dir.parentFile
        val file = File(assertNotNull(dir), "tools/i18n/packs/$id.kui.gz")
        return UiTable.read(GZIPInputStream(file.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8), id, tag)
    }

    /** The screens as the settings draw them with the translation [id] on the phone (the activity's resources), or without. */
    @Composable
    private fun Translated(id: String?, tag: String = id.orEmpty(), content: @Composable () -> Unit) {
        val base = LocalResources.current
        val res = remember { if (id == null) base else UiResources(base, table(id, tag)) }
        CompositionLocalProvider(LocalResources provides res) { TranslatedDirection(content) }
    }

    private fun shot(name: String) {
        val dir = System.getenv("KAON_SCREENSHOTS") ?: return
        File(dir).mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun home(id: String?, tag: String = id.orEmpty()) {
        rule.setContent {
            Translated(id, tag) {
                KaonTheme(dark) { HomeScreen(rememberPrefsModel(prefs), ImeStatus.NONE, VoiceAddonState.NOT_INSTALLED, false, "1.0", onNavigate = {}) }
            }
        }
    }

    /** Where [text] starts and ends, as parts of the screen's width. */
    private fun span(text: String): Pair<Float, Float> {
        val width = rule.onRoot().fetchSemanticsNode().size.width.toFloat()
        // the text itself, not the row it is merged into (which spans the width either way)
        val b = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return b.left / width to b.right / width
    }

    @Test
    fun withoutATranslationHomeIsEnglishAndLeftToRight() {
        home(null)
        rule.onNodeWithText("Typing").assertExists()
        rule.onNodeWithText("Privacy").assertExists()
        assertTrue(span("Typing").first < 0.4f, "starts at the left")
    }

    @Test
    fun homeInSpanish() {
        home("es")
        for (t in listOf("Escritura", "Gestos y escritura deslizando", "Apariencia", "Idiomas y distribuciones", "Privacidad", "Acerca de")) {
            rule.onNodeWithText(t).assertExists()
        }
        rule.onNodeWithText("Continuar la configuración").assertExists()
        assertTrue(span("Escritura").first < 0.4f, "left to right")
        shot("home-es")
    }

    @Test
    fun homeInJapanese() {
        home("ja")
        rule.onNodeWithText("入力").assertExists()
        rule.onNodeWithText("プライバシー").assertExists()
        assertTrue(span("入力").first < 0.4f, "left to right")
        shot("home-ja")
    }

    /** Arabic is mirrored, also on a phone whose own language is English (an Android before 13 told so in Settings). */
    @Test
    fun homeInArabicIsMirrored() {
        home("ar")
        rule.onNodeWithText("الكتابة").assertExists()
        rule.onNodeWithText("الخصوصية").assertExists()
        val (start, end) = span("الكتابة")
        assertTrue(end > 0.6f && start > 0.3f, "right to left: the row's text is at the right ($start, $end)")
        shot("home-ar")
    }

    /** Hebrew, Persian and Urdu are right to left as well, like Arabic. */
    @Test
    fun homeInHebrewIsMirrored() = mirroredHome("he", "הקלדה", "פרטיות")

    @Test
    fun homeInPersianIsMirrored() = mirroredHome("fa", "تایپ", "حریم خصوصی")

    @Test
    fun homeInUrduIsMirrored() = mirroredHome("ur", "ٹائپنگ", "رازداری")

    private fun mirroredHome(id: String, typing: String, privacy: String) {
        home(id)
        rule.onNodeWithText(typing).assertExists()
        rule.onNodeWithText(privacy).assertExists()
        val (start, end) = span(typing)
        assertTrue(end > 0.6f && start > 0.3f, "right to left in $id: the row's text is at the right ($start, $end)")
        shot("home-$id")
    }

    /** Thai is left to right. */
    @Test
    fun homeInThai() {
        home("th")
        rule.onNodeWithText("การพิมพ์").assertExists()
        rule.onNodeWithText("ความเป็นส่วนตัว").assertExists()
        assertTrue(span("การพิมพ์").first < 0.4f, "left to right")
        shot("home-th")
    }

    @Test
    fun kaonsLanguageIsOnTheLanguagesScreenInTheTranslation() {
        rule.setContent { Translated("es") { KaonTheme(dark) { LanguagesScreen(rememberPrefsModel(prefs)) {} } } }
        rule.onNodeWithText("Idioma de la app").performScrollTo().assertExists()
        rule.onNodeWithText("Sugerir Kaon en el idioma del teléfono").performScrollTo().assertExists()
        shot("languages-es")
    }

    private class OneTranslation(var state: PackState) : LanguagePacksHost {
        var downloads = 0
        override val packs: List<PackRow>
            get() = listOf(PackRow("es", listOf("es"), listOf(PackFileKind.UI), 1, 43_715, 160_000, state))
        override fun download(id: String, thenAdd: String?) { downloads++ }
        override fun cancel() {}
        override fun remove(id: String) {}
        override fun dismiss(id: String) {}
        override fun refresh() {}
    }

    /** Home offers the phone's language on a tap (never by itself); "Not now" turns the offer off for good. */
    @Test
    fun homeOffersThePhonesLanguageAndNotNowTurnsTheOfferOff() {
        val host = OneTranslation(PackState.Missing)
        rule.setContent {
            KaonTheme(dark) {
                HomeScreen(
                    rememberPrefsModel(prefs), ImeStatus.NONE, VoiceAddonState.NOT_INSTALLED, false, "1.0",
                    translationOffer = { HomeTranslationOffer(rememberPrefsModel(prefs), host, "es") }, onNavigate = {},
                )
            }
        }
        rule.onNodeWithText("Kaon in Español", substring = true).assertExists()
        assertEquals(0, host.downloads, "nothing is downloaded without a tap")
        shot("home-offer")
        rule.onNodeWithText("Not now").performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.uiLanguageOffer)
        assertTrue(rule.onAllNodesWithText("Kaon in Español", substring = true).fetchSemanticsNodes().isEmpty(), "the offer is gone")
    }

    @Test
    fun aTapOnTheOfferDownloadsIt() {
        val host = OneTranslation(PackState.Missing)
        rule.setContent { KaonTheme(dark) { HomeTranslationOffer(rememberPrefsModel(prefs), host, "es") } }
        rule.onNodeWithText("Download").performClick()
        rule.waitForIdle()
        assertEquals(1, host.downloads)
    }

    @Test
    fun theOfferIsNotShownWhenItIsOffOrTheTranslationIsThere() {
        prefs.uiLanguageOffer = false
        val host = OneTranslation(PackState.Missing)
        rule.setContent { KaonTheme(dark) { HomeTranslationOffer(rememberPrefsModel(prefs), host, "es") } }
        assertTrue(rule.onAllNodesWithText("Kaon in Español", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
