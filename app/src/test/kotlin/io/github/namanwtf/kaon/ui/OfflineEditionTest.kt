package io.github.namanwtf.kaon.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.fetchLabel
import io.github.namanwtf.kaon.ui.screens.rememberFetch
import io.github.namanwtf.kaon.ui.screens.whereToGet
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import io.github.namanwtf.kaon.updates.ImportedFiles
import io.github.namanwtf.kaon.updates.Transport
import org.junit.Assume.assumeFalse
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The two editions (docs/UPDATES.md, "The offline edition"). Run as usual, this is the standard edition, which must behave
 * exactly as before; CI's `offline` job runs it again with -Pkaon.edition=offline, where the offline edition's tests run instead.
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

    private val files = listOf(
        ReleaseFile("hi.dict.gz", "langpacks-3", alsoIn = "langpacks-2"),
        ReleaseFile("hi.words.gz", "langpacks-3", alsoIn = "langpacks-2"),
        ReleaseFile("libkaontranslate-arm64-v8a.so", "translate-engine-1"),
    )

    /** The label and note a confirmation shows, as one text. */
    private fun confirmationText(): String {
        rule.setContent { Text("[" + fetchLabel(R.string.ui_upd_try_again) + "]" + whereToGet(files)) }
        return rule.onNodeWithText("[", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
    }

    // ---- the standard edition: everything as before ----

    @Test
    fun theStandardEditionDownloadsAsBefore() {
        assumeFalse(Edition.OFFLINE)
        assertTrue(Transport.forFiles(emptyList()) is UrlConnectionClient)
        assertTrue(Transport.forUpdates() is UrlConnectionClient)
    }

    @Test
    fun theStandardUpdatesScreenIsUnchanged() {
        assumeFalse(Edition.OFFLINE)
        rule.setContent { KaonTheme(theme) { UpdatesScreen(FakeHost(), "0.1.36", {}, {}) } }
        rule.onNodeWithText("Check for updates").assertExists()
        assertTrue(rule.onAllNodesWithText("offline edition", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theStandardEditionRunsADownloadAtOnceWithoutAPicker() {
        assumeFalse(Edition.OFFLINE)
        var ran = 0
        rule.setContent {
            val fetch = rememberFetch()
            LaunchedEffect(Unit) { fetch { ran++ } }
        }
        rule.waitForIdle()
        assertEquals(1, ran)
    }

    @Test
    fun theStandardEditionKeepsItsLabelsAndAddsNoNote() {
        assumeFalse(Edition.OFFLINE)
        assertEquals("[Try again]", confirmationText())
    }

    // ---- the offline edition (-Pkaon.edition=offline) ----

    @Test
    fun theOfflineEditionImportsAndNeverChecks() {
        assumeTrue(Edition.OFFLINE)
        assertTrue(Transport.forFiles(emptyList()) is PickedFilesClient)
        val e = assertFailsWith<UpdateException> { Transport.forUpdates().get("https://api.github.com/repos/namanwtf/kaon/releases/latest", emptyMap()) }
        assertEquals(ErrorKind.NOT_IMPORTED, e.error.kind)
    }

    @Test
    fun theOfflineUpdatesScreenHasNoCheckNoSwitchAndSaysWhereNewVersionsAre() {
        assumeTrue(Edition.OFFLINE)
        val host = FakeHost()
        rule.setContent { KaonTheme(theme) { UpdatesScreen(host, "0.1.36, offline edition", {}, {}) } }
        rule.onNodeWithText("Kaon 0.1.36, offline edition. This edition has no internet permission", substring = true).assertExists()
        rule.onNodeWithText("kaon-offline-(version)-(phone type).apk", substring = true).assertExists()
        rule.onNodeWithText("Nothing. Without the internet permission", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("What's imported").performScrollTo().assertExists()
        assertTrue(rule.onAllNodesWithText("Check for updates").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Check when Kaon settings opens").fetchSemanticsNodes().isEmpty())
        rule.waitForIdle()
        assertEquals(emptyList(), host.calls)
    }

    @Test
    fun anOfflineConfirmationNamesEachFileAndItsRelease() {
        assumeTrue(Edition.OFFLINE)
        val text = confirmationText()
        assertTrue(text.startsWith("[Import files]"), text)
        assertTrue("Release langpacks-3: (or the same files from langpacks-2)\n• hi.dict.gz\n• hi.words.gz" in text, text)
        assertTrue("Release translate-engine-1:\n• libkaontranslate-arm64-v8a.so" in text, text)
        assertTrue("github.com/namanwtf/kaon/releases" in text, text)
    }

    // ---- both ----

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
    fun everyReplacedStringKeepsItsArgumentsAndSaysImport() {
        val main = strings(repoRoot().resolve("app/src/main/res/values").listFiles()!!.filter { it.name.endsWith(".xml") })
        val replaced = strings(listOf(repoFile("app/src/offline/res/values/strings_offline_edition.xml")))
        assertTrue(replaced.size > 40, "only ${replaced.size} offline strings")
        for ((name, text) in replaced) {
            val standard = main[name]
            assertTrue(standard != null, "strings_offline_edition.xml: $name replaces no string of app/src/main/res")
            assertEquals(args(standard), args(text), "the arguments of $name")
            assertFalse(Regex("(?i)\\bdownload").containsMatchIn(text), "$name still says download: $text")
        }
        // the offline edition's own words are only in its build: none in the standard edition's resources
        val own = strings(listOf(repoFile("app/src/offline/res/values/strings_offline.xml")))
        assertTrue(own.keys.all { it.startsWith("ui_offline_") && it !in main }, own.keys.toString())
        val words = repoFile("app/src/offline/kotlin/io/github/namanwtf/kaon/ui/screens/OfflineWords.kt").readText()
        for (name in own.keys) assertTrue("R.string.$name" in words, "OfflineWords does not offer $name")
    }

    /** The edition is a constant, so each edition's APK carries only its own branches (R8 removes the other's code and words). */
    @Test
    fun theEditionIsAConstantOfItsSourceSet() {
        assertTrue("const val OFFLINE = false" in repoFile("app/src/standard/kotlin/io/github/namanwtf/kaon/Edition.kt").readText())
        assertTrue("const val OFFLINE = true" in repoFile("app/src/offline/kotlin/io/github/namanwtf/kaon/Edition.kt").readText())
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
