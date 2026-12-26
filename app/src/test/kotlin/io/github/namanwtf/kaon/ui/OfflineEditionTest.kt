package io.github.namanwtf.kaon.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.EditionPreview
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.screens.LocalOfflineEdition
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.fetchLabel
import io.github.namanwtf.kaon.ui.screens.rememberFetch
import io.github.namanwtf.kaon.ui.screens.whereToGet
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import io.github.namanwtf.kaon.updates.ImportedFiles
import io.github.namanwtf.kaon.updates.Transport
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The offline edition (docs/UPDATES.md, "The offline edition"): its screens, rendered here with [LocalOfflineEdition], and the
 * guarantee that the standard edition, which these tests are built as, behaves exactly as before.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class OfflineEditionTest {
    @get:Rule
    val rule = createComposeRule()

    private val theme = UiThemeSpec(dark = true, dynamic = false, amoled = false)

    private class FakeHost : UpdatesHost {
        override var state: UpdateState by mutableStateOf(UpdateState.Idle)
        override var checkOnOpen: Boolean by mutableStateOf(false)
        override val canSelfUpdate = true
        val calls = ArrayList<String>()
        override fun check() { calls += "check" }
        override fun download() { calls += "download" }
        override fun install() { calls += "install" }
        override fun cancel() { calls += "cancel" }
        override fun dismiss() { calls += "dismiss" }
        override fun reopenConfirmation() { calls += "reopen" }
    }

    @Test
    fun theseTestsAreTheStandardEditionWhichDownloadsAsBefore() {
        assertFalse(Edition.OFFLINE)
        assertTrue(Transport.forFiles(emptyList()) is UrlConnectionClient)
        assertTrue(Transport.forUpdates() is UrlConnectionClient)
    }

    @Test
    fun theOfflineUpdatesScreenHasNoCheckNoSwitchAndSaysWhereNewVersionsAre() {
        assumeTrue("only debug builds render the other edition", EditionPreview.ALLOWED)
        val host = FakeHost()
        rule.setContent {
            CompositionLocalProvider(LocalOfflineEdition provides true) {
                KaonTheme(theme) { UpdatesScreen(host, "0.1.36, offline edition", {}, {}) }
            }
        }
        rule.onNodeWithText("Kaon 0.1.36, offline edition. This edition has no internet permission", substring = true).assertExists()
        rule.onNodeWithText("kaon-offline-(version)-(phone type).apk", substring = true).assertExists()
        rule.onNodeWithText("Nothing. Without the internet permission", substring = true).performScrollTo().assertExists()
        assertTrue(rule.onAllNodesWithText("Check for updates").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Check when Kaon settings opens").fetchSemanticsNodes().isEmpty())
        rule.waitForIdle()
        assertEquals(emptyList(), host.calls)
    }

    @Test
    fun theStandardUpdatesScreenIsUnchanged() {
        rule.setContent { KaonTheme(theme) { UpdatesScreen(FakeHost(), "0.1.36", {}, {}) } }
        rule.onNodeWithText("Check for updates").assertExists()
        assertTrue(rule.onAllNodesWithText("offline edition", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aConfirmationNamesEachFileAndItsReleaseOnlyInTheOfflineEdition() {
        assumeTrue("only debug builds render the other edition", EditionPreview.ALLOWED)
        val files = listOf(
            ReleaseFile("hi.dict.gz", "langpacks-3", alsoIn = "langpacks-2"),
            ReleaseFile("hi.words.gz", "langpacks-3", alsoIn = "langpacks-2"),
            ReleaseFile("libkaontranslate-arm64-v8a.so", "translate-engine-1"),
        )
        var offline by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalOfflineEdition provides offline) {
                Text("[" + fetchLabel(R.string.ui_upd_try_again) + "]" + whereToGet(files))
            }
        }
        val text = rule.onNodeWithText("[", substring = true).fetchSemanticsNode().config
            .let { it[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") }
        assertTrue(text.startsWith("[Import files]"), text)
        assertTrue("Release langpacks-3: (or the same files from langpacks-2)\n• hi.dict.gz\n• hi.words.gz" in text, text)
        assertTrue("Release translate-engine-1:\n• libkaontranslate-arm64-v8a.so" in text, text)
        assertTrue("github.com/namanwtf/kaon/releases" in text, text)

        offline = false
        rule.waitForIdle()
        rule.onNodeWithText("[Try again]").assertExists()
    }

    @Test
    fun theStandardEditionRunsADownloadAtOnceWithoutAPicker() {
        var ran = 0
        rule.setContent {
            val fetch = rememberFetch()
            androidx.compose.runtime.LaunchedEffect(Unit) { fetch { ran++ } }
        }
        rule.waitForIdle()
        assertEquals(1, ran)
    }

    @Test
    fun importedFilesAreKeptNewestFirstAndAtMost64() {
        ImportedFiles.clear()
        try {
            for (i in 1..70) ImportedFiles.add("content://picked/$i", PickedFile("f$i", 1) { ByteArrayInputStream(byteArrayOf(1)) })
            val all = ImportedFiles.all()
            assertEquals(64, all.size)
            assertEquals("f70", all.first().name)
            assertEquals("f7", all.last().name)
            // picking a file again moves it to the front instead of adding it twice
            ImportedFiles.add("content://picked/10", PickedFile("f10", 1) { ByteArrayInputStream(byteArrayOf(1)) })
            assertEquals("f10", ImportedFiles.all().first().name)
            assertEquals(64, ImportedFiles.all().size)
        } finally {
            ImportedFiles.clear()
        }
    }

    /** Each word the offline edition changes keeps the arguments of the string it replaces, so no screen can crash or lose a value. */
    @Test
    fun everyOfflineStringReplacesAStandardOneWithTheSameArguments() {
        val main = strings(repoRoot().resolve("app/src/main/res/values").listFiles()!!.filter { it.name.endsWith(".xml") })
        val offline = strings(repoRoot().resolve("app/src/offline/res/values").listFiles()!!.filter { it.name.endsWith(".xml") })
        assertTrue(offline.size > 40, "only ${offline.size} offline strings")
        for ((name, text) in offline) {
            val standard = main[name]
            assertTrue(standard != null, "app/src/offline/res: $name replaces no string of app/src/main/res")
            assertEquals(args(standard), args(text), "the arguments of $name")
            assertFalse(Regex("(?i)\\bdownload").containsMatchIn(text), "$name still says download: $text")
        }
    }

    /** Release builds follow the edition's constant alone, so R8 removes the other edition's screens and words from the APK. */
    @Test
    fun releaseBuildsCannotShowTheOtherEdition() {
        assertTrue(Regex("const val ALLOWED = false").containsMatchIn(repoFile("app/src/release/kotlin/io/github/namanwtf/kaon/EditionPreview.kt").readText()))
        assertTrue(Regex("const val OFFLINE = false").containsMatchIn(repoFile("app/src/standard/kotlin/io/github/namanwtf/kaon/Edition.kt").readText()))
        assertTrue(Regex("const val OFFLINE = true").containsMatchIn(repoFile("app/src/offline/kotlin/io/github/namanwtf/kaon/Edition.kt").readText()))
    }

    /** The offline edition's manifest takes away both network permissions, which nothing else can give back. */
    @Test
    fun theOfflineManifestRemovesBothNetworkPermissions() {
        val manifest = repoFile("app/src/offline/AndroidManifest.xml").readText()
        for (p in listOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES")) {
            assertTrue(Regex("<uses-permission\\s+android:name=\"$p\"\\s+tools:node=\"remove\"\\s*/>").containsMatchIn(manifest), p)
        }
    }

    private fun strings(files: List<File>): Map<String, String> = files.flatMap { f ->
        Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }.toMap()

    private fun args(text: String): List<String> = Regex("%(\\d+\\$)?[sdf]").findAll(text).map { it.value }.toList().sorted()
}
