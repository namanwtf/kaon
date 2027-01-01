package io.github.namanwtf.kaon.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.PackFlavor
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.AccurateVoiceRow
import io.github.namanwtf.kaon.ui.screens.UpdatesScreen
import io.github.namanwtf.kaon.ui.screens.WritingHelpScreen
import io.github.namanwtf.kaon.ui.screens.fetchLabel
import io.github.namanwtf.kaon.ui.screens.rememberFetch
import io.github.namanwtf.kaon.ui.screens.whereToGet
import io.github.namanwtf.kaon.ui.state.BuiltInVoice
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import io.github.namanwtf.kaon.updates.ImportedFiles
import io.github.namanwtf.kaon.updates.LanguagePacksController
import io.github.namanwtf.kaon.updates.Transport
import io.github.namanwtf.kaon.updates.WritingHelpController
import io.github.namanwtf.kaon.writing.WritingCatalog
import io.github.namanwtf.kaon.writing.WritingStore
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executor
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

    private class FakeSpeech(initial: SpeechModelState) : SpeechModelHost {
        override var state: SpeechModelState by mutableStateOf(initial)
        val calls = ArrayList<String>()
        override fun download() { calls += "download" }
        override fun cancel() { calls += "cancel" }
        override fun remove() { calls += "remove" }
        override fun dismiss() { calls += "dismiss" }
        override fun refresh() {}
    }

    /** Voice typing with its speech model on the phone and the more accurate one not yet: the row that offers it ("More voice options"). */
    private fun showAccurateOffer(accurate: FakeSpeech) {
        val voice = BuiltInVoice(FakeSpeech(SpeechModelState.Ready(60L shl 20)), micGranted = true, onAllowMic = {}, onUninstallAddon = {}, accurate = accurate)
        rule.setContent { KaonTheme(theme) { AccurateVoiceRow(voice) } }
    }

    /** Writing help's controller on an empty folder, for this phone type: nothing on the phone, nothing downloaded. */
    private fun writingHelp(): WritingHelpController {
        val root = Files.createTempDirectory("writing").toFile().also { it.deleteOnExit() }
        val store = WritingStore(root, WritingCatalog.BUILT_IN, "arm64-v8a")
        val never = Executor { error("nothing runs in this test") }
        return WritingHelpController(store, { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files) }, never, { it() }, supported = true)
    }

    /** The sticker pack of this build's catalog (assets/stickers.tsv), on an empty folder: nothing on the phone, nothing downloaded. */
    private fun stickers(): io.github.namanwtf.kaon.updates.StickersController {
        val pins = repoFile("app/src/main/assets/stickers.tsv").inputStream().use { io.github.namanwtf.kaon.keyboard.stickers.StickerPins.parse(it) }
        val root = Files.createTempDirectory("stickers").toFile().also { it.deleteOnExit() }
        val never = Executor { error("nothing runs in this test") }
        return io.github.namanwtf.kaon.updates.StickersController(
            root, pins, { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files) }, null, never, { it() },
        )
    }

    /** The language packs of this build's catalog (assets/langpacks.tsv), or another [flavor]'s, on an empty folder. */
    private fun languagePacks(flavor: PackFlavor = PackFlavor.LANGUAGE): LanguagePacksController {
        val catalog = repoFile("app/src/main/assets/" + flavor.asset).inputStream().use { LanguagePackCatalog.parse(it, flavor) }
        val root = Files.createTempDirectory("langpacks").toFile().also { it.deleteOnExit() }
        val never = Executor { error("nothing runs in this test") }
        return LanguagePacksController(LanguagePackStore(root, catalog), { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files) },
            never, { it() }, addLayout = {}, disk = Executor { it.run() })
    }

    private fun text(prefix: String): String =
        rule.onNodeWithText(prefix, substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")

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

    @Test
    fun theStandardMoreAccurateVoiceDownloadsAtOnceWithItsOwnWords() {
        assumeFalse(Edition.OFFLINE)
        val accurate = FakeSpeech(SpeechModelState.Missing)
        showAccurateOffer(accurate)
        val offer = context().getString(R.string.ui_voice_row_accurate_missing, VoiceModels.ACCURATE_MEGABYTES)
        assertEquals(offer, text(offer.take(20)), "its size, and no file list")
        assertTrue(rule.onAllNodesWithText("Release ", substring = true).fetchSemanticsNodes().isEmpty(), "no file list is added")
        rule.onNodeWithContentDescription("Download more accurate voice").performClick()
        rule.waitForIdle()
        assertEquals(listOf("download"), accurate.calls)
    }

    @Test
    fun theStandardWritingHelpNamesNoFilesAndDownloadsOnTheConfirmation() {
        assumeFalse(Edition.OFFLINE)
        val host = writingHelp()
        assertEquals(emptyList(), host.releaseFiles)
        rule.setContent { KaonTheme(theme) { WritingHelpScreen(rememberPrefsModel(KaonPrefs.from(context())), host) {} } }
        rule.onNodeWithText("Download").performScrollTo().performClick()
        val body = text("In all ")
        assertFalse("github.com/namanwtf/kaon/releases" in body, body)
        assertTrue(rule.onAllNodesWithText("Import files").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theStandardStickerPackNamesNoFilesAndDownloadsOnTheConfirmation() {
        assumeFalse(Edition.OFFLINE)
        val host = stickers()
        assertEquals(emptyList(), host.releaseFiles)
        rule.setContent { KaonTheme(theme) { io.github.namanwtf.kaon.ui.screens.StickersScreen(rememberPrefsModel(KaonPrefs.from(context())), host) {} } }
        rule.onNodeWithText("Download").performScrollTo().performClick()
        val body = text("stickers from Microsoft")
        assertTrue("github.com/namanwtf/kaon" in body, body)
        assertFalse("github.com/namanwtf/kaon/releases" in body, body)
        assertTrue(rule.onAllNodesWithText("Import files").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theStandardLanguagePacksNameNoFiles() {
        assumeFalse(Edition.OFFLINE)
        assertTrue(languagePacks().packs.all { it.releaseFiles.isEmpty() })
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

    /** "More accurate voice" (voicemodels.tsv): its card names its one file and its release, and Import opens the picker first. */
    @Test
    fun theOfflineMoreAccurateVoiceNamesItsFileAndImports() {
        assumeTrue(Edition.OFFLINE)
        val accurate = FakeSpeech(SpeechModelState.Missing)
        showAccurateOffer(accurate)
        val card = text("Release ${VoiceModels.ACCURATE_TAG}:")
        assertTrue("Release ${VoiceModels.ACCURATE_TAG}:\n• ${VoiceModels.ACCURATE_FILE}" in card, card)
        assertEquals("voice-models-2", VoiceModels.ACCURATE_TAG)
        rule.onNodeWithContentDescription("Import more accurate voice").assertExists()
        assertTrue(rule.onAllNodesWithText("Download", substring = true).fetchSemanticsNodes().isEmpty())
        // and when an import stopped: Import files again, never a download
        accurate.state = SpeechModelState.Failed(io.github.namanwtf.kaon.updater.UpdateError(ErrorKind.NOT_IMPORTED, VoiceModels.ACCURATE_FILE))
        rule.onNodeWithText("Still needed: ${VoiceModels.ACCURATE_FILE}", substring = true).assertExists()
        rule.onNodeWithText("Import files").assertExists()
    }

    /** Writing help (writing.tsv): the confirmation names the model and this phone's engine with their release. */
    @Test
    fun theOfflineWritingHelpNamesItsTwoFilesAndImports() {
        assumeTrue(Edition.OFFLINE)
        val host = writingHelp()
        val release = WritingCatalog.BUILT_IN.release
        assertEquals("writing-help-2", release)
        assertEquals(listOf(ReleaseFile("SmolLM2-135M-Instruct-Q4_K_M.gguf", release), ReleaseFile("libkaonwriting-arm64-v8a.so", release)), host.releaseFiles)
        // the larger model, when picked, is the one named
        host.select(true)
        assertEquals(listOf(ReleaseFile("granite-4.0-350m-Q4_K_M.gguf", release), ReleaseFile("libkaonwriting-arm64-v8a.so", release)), host.releaseFiles)
        host.select(false)
        rule.setContent { KaonTheme(theme) { WritingHelpScreen(rememberPrefsModel(KaonPrefs.from(context())), host) {} } }
        rule.onNodeWithText("Writing help: ", substring = true).assertExists()
        rule.onNodeWithText("Import").performScrollTo().performClick()
        val body = text("In all ")
        assertTrue("Release $release:\n• SmolLM2-135M-Instruct-Q4_K_M.gguf\n• libkaonwriting-arm64-v8a.so" in body, body)
        assertTrue("github.com/namanwtf/kaon/releases" in body, body)
        rule.onNodeWithText("Import writing help?").assertExists()
        rule.onNodeWithText("Import files").assertExists()
        assertTrue(rule.onAllNodesWithText("Download", substring = true).fetchSemanticsNodes().isEmpty())
    }

    /** The sticker pack (stickers.tsv): the confirmation names its one file with its release, and imports it. */
    @Test
    fun theOfflineStickerPackNamesItsFileAndImports() {
        assumeTrue(Edition.OFFLINE)
        val host = stickers()
        val release = "stickers-1"
        val name = "kaon-stickers-fluent-3d-1.zip"
        assertEquals(listOf(ReleaseFile(name, release)), host.releaseFiles)
        rule.setContent { KaonTheme(theme) { io.github.namanwtf.kaon.ui.screens.StickersScreen(rememberPrefsModel(KaonPrefs.from(context())), host) {} } }
        rule.onNodeWithText("to import", substring = true).assertExists()
        rule.onNodeWithText("Import").performScrollTo().performClick()
        val body = text("stickers from Microsoft")
        assertTrue("Release $release:\n• $name" in body, body)
        assertTrue("github.com/namanwtf/kaon/releases" in body, body)
        rule.onNodeWithText("Import the sticker pack?").assertExists()
        rule.onNodeWithText("Import files").assertExists()
        assertTrue(rule.onAllNodesWithText("Download", substring = true).fetchSemanticsNodes().isEmpty())
    }

    /**
     * Korean, Japanese and Chinese (language-packs-3, Traditional Chinese from language-packs-4) go through the language packs'
     * import like every pack: each names its files in the release of the catalog, with no older release to fall back to; a pack
     * of the first release names that too. Traditional Chinese names the Chinese dictionary and OpenCC's table.
     */
    @Test
    fun theOfflineLanguagePacksNameTheCjkFilesOfTheirRelease() {
        assumeTrue(Edition.OFFLINE)
        val packs = languagePacks().packs.associateBy { it.id }
        assertEquals(listOf(ReleaseFile("ko.kdic.gz", "language-packs-4")), packs.getValue("ko").releaseFiles)
        assertEquals(listOf(ReleaseFile("ja.kconv.gz", "language-packs-4")), packs.getValue("ja").releaseFiles)
        // the Chinese dictionary of language-packs-3 (its `older` line) is accepted on import as well
        assertEquals(listOf(ReleaseFile("zh.kconv.gz", "language-packs-4", alsoIn = "language-packs-3")), packs.getValue("zh").releaseFiles)
        assertEquals(
            listOf(ReleaseFile("zh.kconv.gz", "language-packs-4", alsoIn = "language-packs-3"), ReleaseFile("zh-hant.kconv.gz", "language-packs-4")),
            packs.getValue("zh-hant").releaseFiles,
        )
        assertTrue(packs.getValue("bn").releaseFiles.any { it.alsoIn == "language-packs-1" })
    }

    /**
     * The "Better suggestions" models name their release, and the four whose model changed since prediction-packs-1 (English,
     * German, French, Portuguese) that release too: its older model is accepted on import (docs/UPDATES.md, "Updating keeps
     * what is on the phone").
     */
    @Test
    fun theOfflinePredictionModelsNameTheReleaseOfTheirOlderVersion() {
        assumeTrue(Edition.OFFLINE)
        val packs = languagePacks(PackFlavor.PREDICTION).packs.associateBy { it.id }
        for (id in listOf("en", "de", "fr", "pt")) {
            assertEquals(listOf(ReleaseFile("$id.kdlm.gz", "prediction-packs-2", alsoIn = "prediction-packs-1")), packs.getValue(id).releaseFiles)
        }
        assertEquals(listOf(ReleaseFile("es.kdlm.gz", "prediction-packs-2")), packs.getValue("es").releaseFiles)
        assertEquals(listOf(ReleaseFile("nl.kdlm.gz", "prediction-packs-2")), packs.getValue("nl").releaseFiles)
    }

    @Test
    fun theEmojiPacksNameTheirFilesOnlyInTheOfflineEdition() {
        val packs = languagePacks(PackFlavor.EMOJI).packs.associateBy { it.id }
        if (!Edition.OFFLINE) {
            assertTrue(packs.values.all { it.releaseFiles.isEmpty() })
            return
        }
        assertEquals(listOf("suggest_de.txt.gz", "chat_de.txt.gz"), packs.getValue("de").releaseFiles.map { it.name })
        assertTrue(packs.values.flatMap { it.releaseFiles }.all { it.release == "emoji-packs-1" })
        assertEquals(3, packs.getValue("ko").releaseFiles.size)
    }

    /**
     * The translation languages (models.tsv) go through the import too: each names its files in the catalog's release, a
     * language of the first release (Hindi) also that one, a language new in it (Japanese, with a vocabulary for each side)
     * only its own.
     */
    @Test
    fun theOfflineTranslationLanguagesNameTheirFilesAndTheFirstRelease() {
        assumeTrue(Edition.OFFLINE)
        val catalog = io.github.namanwtf.kaon.translate.ModelCatalog.BUILT_IN
        val root = Files.createTempDirectory("translate").toFile().also { it.deleteOnExit() }
        val never = Executor { error("nothing runs in this test") }
        val c = io.github.namanwtf.kaon.updates.TranslationModelsController(
            io.github.namanwtf.kaon.translate.ModelStore(root, catalog), catalog,
            { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files) },
            background = never, onMain = { it() }, supported = true, disk = Executor { it.run() },
        )
        c.refresh()
        val byCode = c.languages.associateBy { it.code }
        val hi = byCode.getValue("hi").releaseFiles
        assertEquals(6, hi.size)
        assertTrue(hi.all { it.release == "translate-models-2" && it.alsoIn == "translate-models-1" }, hi.toString())
        val ja = byCode.getValue("ja").releaseFiles
        assertEquals(7, ja.size)
        assertTrue(ja.all { it.release == "translate-models-2" && it.alsoIn == null }, ja.toString())
        assertTrue(ja.any { it.name == "srcvocab.enja.spm.gz" } && ja.any { it.name == "trgvocab.enja.spm.gz" }, ja.toString())
    }

    // ---- both ----

    /**
     * Every download of the app reaches its files through the edition's [Transport]: no class of the shared code names the
     * updater's connection class (only the standard edition's Transport does), so the offline edition can contain none
     * (tools/privacy_check.py --offline checks its APK) and imports every file instead.
     */
    @Test
    fun everyDownloadGoesThroughTheEditionsTransport() {
        val sources = repoRoot().resolve("app/src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.size > 100)
        var fetchers = 0
        for (f in sources) {
            val text = f.readText()
            assertFalse("UrlConnectionClient" in text, "${f.name} names the connection class: use Transport.forFiles / forUpdates")
            for (m in Regex("Fetcher\\(([A-Za-z]+)").findAll(text)) {
                fetchers++
                assertEquals("Transport", m.groupValues[1], "${f.name}: a Fetcher not made from the edition's Transport")
            }
        }
        // the speech model and the more accurate voice, translation (models, engine), language and prediction packs, writing help, updates
        assertTrue(fetchers >= 9, "only $fetchers downloads found")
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

    private fun context(): android.content.Context = ApplicationProvider.getApplicationContext()

    private fun strings(files: List<File>): Map<String, String> = files.flatMap { f ->
        Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }.toMap()

    private fun args(text: String): List<String> = Regex("%(\\d+\\$)?[sdf]").findAll(text).map { it.value }.toList().sorted()
}
