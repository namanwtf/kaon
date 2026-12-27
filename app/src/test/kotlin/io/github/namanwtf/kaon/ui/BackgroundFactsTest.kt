package io.github.namanwtf.kaon.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ui.screens.BackgroundScreen
import io.github.namanwtf.kaon.ui.state.BackgroundFacts
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import io.github.namanwtf.kaon.updater.HostPolicy
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "What Kaon does in the background" says what it says because these tests hold every list on it against the real app: the
 * merged manifest (what Android sees), the manifest file, the sources of every module the keyboard is made of, the updater's
 * host list and the add-on's manifest. A change that makes the page untrue fails here, with a message that says what to update.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class BackgroundFactsTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pm: PackageManager get() = context.packageManager

    private fun info(flags: Int) = pm.getPackageInfo(context.packageName, flags)

    // the permission some AndroidX versions declare and hold themselves, to protect their own receiver registrations
    private fun isOwnReceiverPermission(p: String) = p.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")

    private fun root() = repoRoot()

    private fun file(path: String): File = repoFile(path)

    // ---- the manifest ----

    @Test
    fun theDeclaredPermissionsAreExactlyTheOnesThePageExplains() {
        val actual = (info(PackageManager.GET_PERMISSIONS).requestedPermissions ?: emptyArray()).filterNot(::isOwnReceiverPermission).toSet()
        assertEquals(BackgroundFacts.permissions.map { it.name }.toSet(), actual, "the app asks for permissions that BackgroundFacts.permissions does not list (or the other way round)")
    }

    @Test
    fun theManifestFileAgreesWithThePermissionsAndHasNoOtherComponents() {
        val text = file("app/src/main/AndroidManifest.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val permissions = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertEquals(BackgroundFacts.permissions.map { it.name }.toSet(), permissions)
        val own = BackgroundFacts.components.filter { it.inManifestFile }
        for (kind in BackgroundFacts.Kind.entries) {
            val tag = kind.name.lowercase()
            val declared = Regex("<$tag\\s+android:name=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toList()
            val expected = own.filter { it.kind == kind }.map { it.classTail }
            assertEquals(expected, declared, "the manifest's <$tag> entries differ from BackgroundFacts.components")
        }
        assertTrue(Regex("android:allowBackup=\"false\"").containsMatchIn(text), "the page says Kaon's data is left out of backups")
        assertTrue(Regex("android:usesCleartextTraffic=\"false\"").containsMatchIn(text), "the page says only secure connections are used")
    }

    @Test
    fun everyComponentAndroidKnowsIsOnThePage() {
        val i = info(PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_ACTIVITIES)
        fun check(kind: BackgroundFacts.Kind, names: List<String>, debugOnly: (String) -> Boolean = { false }) {
            val listed = BackgroundFacts.components.filter { it.kind == kind }.map { it.classTail }
            for (n in names) {
                if (debugOnly(n)) continue
                assertTrue(listed.any { n.endsWith(it) }, "the app has a $kind '$n' that the page does not mention: add it to BackgroundFacts.components with a sentence")
            }
            for (l in listed) assertTrue(names.any { it.endsWith(l) }, "the page mentions a $kind '$l' that the app no longer has")
        }
        check(BackgroundFacts.Kind.SERVICE, i.services.orEmpty().map { it.name })
        check(BackgroundFacts.Kind.RECEIVER, i.receivers.orEmpty().map { it.name })
        check(BackgroundFacts.Kind.PROVIDER, i.providers.orEmpty().map { it.name })
        // the debug build adds the screens of the emulator tests and of Compose's tooling; the release build has only ours
        check(BackgroundFacts.Kind.ACTIVITY, i.activities.orEmpty().map { it.name }) { n ->
            n.contains(".debug.") || n.endsWith("EditorTestActivity") || n.startsWith("androidx.compose.ui.tooling") || n.startsWith("androidx.activity.") || n.endsWith("ComponentActivity")
        }
    }

    @Test
    fun theKeyboardServiceIsGuardedByTheSystemsInputMethodPermission() {
        val service = info(PackageManager.GET_SERVICES).services!!.single { it.name.endsWith(".ime.KaonInputMethodService") }
        assertEquals("android.permission.BIND_INPUT_METHOD", service.permission, "only Android may bind the keyboard")
    }

    @Test
    fun theSpellCheckerIsBoundOnlyByAndroidAndNeverBeforeTheFirstUnlock() {
        val services = info(PackageManager.GET_SERVICES).services!!
        assertEquals(4, services.size, "the keyboard, the spell checker, the translator and writing help, nothing else")
        val translator = services.single { it.name.endsWith(".translation.TranslationService") }
        assertTrue(!translator.exported, "the page says no other app can start the translator")
        assertTrue(translator.processName.endsWith(":translate"), "and that it runs in a process of its own: ${translator.processName}")
        val writing = services.single { it.name.endsWith(".writing.WritingService") }
        assertTrue(!writing.exported, "the page says no other app can start writing help")
        assertTrue(writing.processName.endsWith(":writing"), "and that it runs in a process of its own: ${writing.processName}")
        val spell = services.single { it.name.endsWith(".spell.KaonSpellCheckerService") }
        assertEquals("android.permission.BIND_TEXT_SERVICE", spell.permission, "only Android may bind the spell checker")
        assertTrue(!spell.directBootAware, "the page says the spell checker never runs before the first unlock")
    }

    @Test
    fun theStartUpHelperRunsOnlyTheProfileInstaller() {
        val provider = info(PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA).providers!!.single { it.name.endsWith("InitializationProvider") }
        val initializers = provider.metaData?.keySet().orEmpty().toList()
        assertEquals(listOf("androidx.profileinstaller.ProfileInstallerInitializer"), initializers, "the page says the start-up helper runs one task, the speed-up installer")
    }

    @Test
    fun theSwipeSharingProviderIsNotExportedAndGrantsAccessPerShare() {
        val provider = info(PackageManager.GET_PROVIDERS).providers!!.single { it.name.endsWith(".ime.swipe.SwipeExportProvider") }
        assertTrue(!provider.exported, "only the app picked in the share sheet may read the file, through a grant")
        assertTrue(provider.grantUriPermissions)
        assertEquals(context.packageName + io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider.SUFFIX, provider.authority)
        assertTrue(!provider.directBootAware)
    }

    @Test
    fun theStickerProviderIsNotExportedAndGrantsAccessPerSticker() {
        val provider = info(PackageManager.GET_PROVIDERS).providers!!.single { it.name.endsWith(".keyboard.stickers.StickerProvider") }
        assertTrue(!provider.exported, "only the app a sticker is sent or shared to may read it, through a grant")
        assertTrue(provider.grantUriPermissions)
        assertEquals(context.packageName + io.github.namanwtf.kaon.keyboard.stickers.StickerProvider.SUFFIX, provider.authority)
        assertTrue(!provider.directBootAware)
    }

    @Test
    fun theSpeedUpReceiverNeedsASystemOnlyPermissionAndIsNotStartedAtBoot() {
        val receiver = info(PackageManager.GET_RECEIVERS).receivers!!.single { it.name.endsWith("ProfileInstallReceiver") }
        assertEquals("android.permission.DUMP", receiver.permission)
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            val hits = pm.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0)
            assertTrue(hits.isEmpty(), "the page says nothing starts at boot, but a receiver listens for $action")
        }
        assertNotNull(receiver)
    }

    @Test
    fun theAppIsLeftOutOfBackups() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    // ---- the network ----

    @Test
    fun theHostsOnThePageAreExactlyTheOnesTheUpdaterMayTalkTo() {
        val source = file("updater/src/main/kotlin/io/github/namanwtf/kaon/updater/Http.kt").readText()
        val block = source.substringAfter("val GITHUB = HostPolicy(").substringBefore(")\n")
        val inCode = Regex("\"([a-z0-9.-]+\\.[a-z]+)\"").findAll(block).map { it.groupValues[1] }.toList()
        assertEquals(BackgroundFacts.updateHosts.sorted(), inCode.sorted(), "BackgroundFacts.updateHosts differs from HostPolicy.GITHUB")
        for (h in BackgroundFacts.updateHosts) assertTrue(HostPolicy.GITHUB.allows("https://$h/x"), "$h is not allowed by the policy")
        assertTrue(!HostPolicy.GITHUB.allows("https://example.com/x"))
        assertTrue(!HostPolicy.GITHUB.allows("http://github.com/x"), "https only")
    }

    // ---- the sources: what the page says Kaon never does ----

    private fun shippedSources(): List<File> {
        val modules = listOf("app", "updater", "voiceclient", "prediction", "swipe", "gestures", "voicecleanup", "voiceengine")
        return modules.map { File(root(), "$it/src/main") }.filter { it.isDirectory }.flatMap { dir ->
            dir.walkTopDown().filter { f -> f.isFile && (f.extension == "kt" || f.extension == "java" || f.name == "AndroidManifest.xml") }.toList()
        }.filter { it.name != "BackgroundFacts.kt" } // the list of what to look for names every pattern
    }

    /** The text a scan looks at: a source without its comments (string literals kept as they are), a manifest without its XML comments. */
    private fun scanned(f: File): String =
        if (f.extension == "xml") f.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "") else withoutKotlinComments(f.readText())

    @Test
    fun noShippedSourceDoesWhatThePageSaysKaonNeverDoes() {
        val files = shippedSources()
        assertTrue(files.size > 100, "the scan found only ${files.size} sources: are the tests running from the app module?")
        val hits = ArrayList<String>()
        for (f in files) {
            val text = scanned(f)
            val path = f.relativeTo(root()).invariantSeparatorsPath
            for (never in BackgroundFacts.never) for (p in never.patterns) {
                if (never.onlyIn == path) continue
                if (p.containsMatchIn(text)) hits += "${f.relativeTo(root())}: matches ${p.pattern} ('${never.id}')"
            }
        }
        assertTrue(hits.isEmpty(), "the page 'What Kaon does in the background' says Kaon never does this; either remove the feature or change BackgroundFacts.never and the page:\n" + hits.joinToString("\n"))
    }

    @Test
    fun onlyTheCopiedTextChipReadsTheClipboardAndOnlyWhenTheKeyboardOpens() {
        val read = BackgroundFacts.never.single { it.id == "clipboard_read" }
        val readers = shippedSources().filter { f -> read.patterns.any { it.containsMatchIn(scanned(f)) } }.map { it.relativeTo(root()).invariantSeparatorsPath }
        assertEquals(listOf(BackgroundFacts.CLIPBOARD_FILE), readers, "one file reads the clipboard")
        val chip = scanned(file(BackgroundFacts.CLIPBOARD_FILE))
        // it asks how old the clip is before it reads the text, and keeps no reference to the clipboard
        assertTrue(chip.indexOf("primaryClipDescription") in 0 until chip.indexOf("primaryClip ?:"), "the age is checked first")
        for (bad in listOf("Thread", "Executor", "postDelayed", "Listener", "SharedPreferences", "Log.")) assertTrue(bad !in chip, "ClipboardChip uses $bad")
        // and the keyboard asks it only when an input view starts for a field
        val service = scanned(file("app/src/main/kotlin/io/github/namanwtf/kaon/ime/KaonInputMethodService.kt"))
        assertEquals(1, Regex("ClipboardChip\\.look\\(").findAll(service).count(), "one place asks for the clipboard")
        assertEquals(0, Regex("ClipboardChip\\.read\\(").findAll(service).count())
        val look = service.substringAfter("private fun lookAtClipboard(").substringBefore("\n    }\n")
        assertTrue("ClipboardChip.look(" in look && "clipAllowedHere()" in look && "clipOn()" in look, look)
        val on = service.substringAfter("private fun clipOn()").substringBefore("\n")
        assertTrue("prefs.clipboardHistory" in on && "clipMarked" in on, on)
        // called when a field starts (and, for the clipboard history only, on a restart that changed the field) and when the
        // history's panel opens
        assertEquals(4, Regex("lookAtClipboard\\(").findAll(service).count(), "defined once, called three times")
        // and the history reads one time stamp (no text) as the keyboard is hidden, only when this visit took clips
        assertEquals(1, Regex("ClipboardChip\\.stampNow\\(").findAll(service).count())
        val end = service.substringAfter("private fun endClipVisit()").substringBefore("\n    }\n")
        assertTrue("ClipboardChip.stampNow(" in end && "clipCapture.visit.isEmpty()) return" in end, end)
    }

    @Test
    fun theBuildFilesNameNoAnalyticsLibrary() {
        val analytics = BackgroundFacts.never.single { it.id == "analytics" }
        for (path in listOf("app/build.gradle.kts", "build.gradle.kts", "settings.gradle.kts", "updater/build.gradle.kts", "voiceclient/build.gradle.kts")) {
            val f = File(root(), path)
            if (!f.isFile) continue
            val text = f.readText()
            for (p in analytics.patterns) assertTrue(!p.containsMatchIn(text), "$path matches ${p.pattern}")
        }
    }

    @Test
    fun theOnlyReceiverRegisteredWhileRunningIsTheOneWaitingForAnInstallResult() {
        // by path from the repository root, so that a file of the same name in another module does not pass for it
        val users = shippedSources().filter { Regex("\\bregisterReceiver\\s*\\(").containsMatchIn(scanned(it)) }.map { it.relativeTo(root()).invariantSeparatorsPath }
        assertEquals(
            listOf(BackgroundFacts.UNLOCK_RECEIVER_FILE, BackgroundFacts.RUNTIME_RECEIVER_FILE).sorted(), users.sorted(),
            "the page lists one receiver that exists only during an install, and the keyboard's wait for the first unlock",
        )
        // the keyboard's: only Android's unlock broadcast, and not exported (no other app can send it anything)
        val service = scanned(file(BackgroundFacts.UNLOCK_RECEIVER_FILE))
        assertEquals(1, Regex("\\bregisterReceiver\\s*\\(").findAll(service).count())
        assertTrue("IntentFilter(Intent.ACTION_USER_UNLOCKED)" in service && "RECEIVER_NOT_EXPORTED" in service, "the unlock receiver is not what the page says")
    }

    // "The keyboard itself has no network code": pinned by NetworkIsolationTest (:updater) and tools/privacy_check.py, not repeated here.

    @Test
    fun theScanSeesEverythingAfterAStringThatLooksLikeTheEndOfAComment() {
        // `arrayOf("*/*")` once made the scan skip about 36 lines of InfoScreens.kt: a string is not a comment
        val code = "val a = arrayOf(\"*/*\")\nval b = 1 // ClipboardManager in a comment\nval c = \"// not a comment\"\n/* ClipData /* nested */ still comment */\nval d = ClipData.newPlainText(\"x\", \"y\")\n"
        val seen = withoutKotlinComments(code)
        assertTrue("ClipData.newPlainText" in seen, "code after the string was dropped: $seen")
        assertTrue("ClipboardManager" !in seen && "nested" !in seen && "still comment" !in seen, "comments were kept: $seen")
        assertTrue("\"// not a comment\"" in seen && "arrayOf(\"*/*\")" in seen, "a string was cut: $seen")
        assertEquals(code.count { it == '\n' }, seen.count { it == '\n' }, "lines are kept so that a hit can be found")
        val info = withoutKotlinComments(file("app/src/main/kotlin/io/github/namanwtf/kaon/ui/screens/InfoScreens.kt").readText())
        assertTrue("fun LicencesScreen" in info && "fun AboutScreen" in info, "the scan of InfoScreens.kt stops early")
    }

    @Test
    fun theNeverPatternsCatchWhatTheyAreMeantFor() {
        fun hits(id: String, code: String) = BackgroundFacts.never.single { it.id == id }.patterns.any { it.containsMatchIn(code) }
        assertTrue(hits("clipboard", "val c = LocalClipboard.current"))
        assertTrue(hits("clipboard", "ClipData.newPlainText(a, b)"))
        assertTrue(hits("clipboard_read", "getSystemService(\"clipboard\")"))
        assertTrue(hits("clipboard_read", "cm.primaryClip"))
        assertTrue(hits("clipboard", "cm.setPrimaryClip(clip)"))
        assertTrue(hits("clipboard", "cm.clearPrimaryClip()"))
        assertTrue(hits("clipboard", "cm.addPrimaryClipChangedListener(l)"))
        assertTrue(hits("notifications", "NotificationChannel(id, name, 3)"))
        assertTrue(hits("notifications", "Notification.Builder(context)"))
        assertTrue(hits("own_services", "startForeground(1, n)"))
        assertTrue(!hits("clipboard", "val clipping = 1"))
    }

    // ---- the add-on and the data ----

    @Test
    fun theVoiceAddonAsksForTheMicrophoneAndHasNoInternet() {
        val text = file("voice/src/main/AndroidManifest.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val permissions = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertEquals(BackgroundFacts.voiceAddonPermissions, permissions, "the page says the add-on holds the microphone permission and nothing else")
        assertTrue(permissions.none { it.contains("INTERNET") })
    }

    @Test
    fun thePageSaysWhenTheKeyboardUsesTheAddonAsTheCodeDecidesIt() {
        val available = { io.github.namanwtf.kaon.voiceclient.VoiceClient.Availability.AVAILABLE }
        fun choose(ready: Boolean, allowed: Boolean, chosen: Boolean, a: () -> io.github.namanwtf.kaon.voiceclient.VoiceClient.Availability) =
            io.github.namanwtf.kaon.dictation.chooseVoiceRoute(ready, allowed, chosen, a)
        val addon = io.github.namanwtf.kaon.dictation.VoiceRoute.ADDON
        // the code: only when the user chose it for now (model not downloaded) or the built-in engine was switched off
        assertTrue(choose(false, true, false, available) != addon, "a missing model alone does not use the add-on")
        assertEquals(addon, choose(false, true, true, available), "chosen for now")
        assertEquals(addon, choose(true, false, false, available), "the built-in engine is off after a crash")
        assertTrue(choose(true, true, true, available) != addon, "once the model is downloaded, never")
        // the page says the same
        val text = context.getString(io.github.namanwtf.kaon.R.string.ui_bg_voice_connect)
        val chosen = context.getString(io.github.namanwtf.kaon.R.string.ui_voice_use_addon)
        assertTrue(text.contains(chosen), "the page names the choice \"$chosen\": $text")
        assertTrue(text.contains("stopped working"), "the page names the crash case: $text")
        assertTrue(!text.contains("uses it until the speech model is downloaded"), "the add-on is not used just because the model is missing: $text")
    }

    @Test
    fun theKeyboardLooksForTheAddonByPackageNameOnly() {
        val text = file("voiceclient/src/main/AndroidManifest.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertTrue(!text.contains("uses-permission"), "the client library asks for no permission")
        assertEquals(2, Regex("<package\\s+android:name=").findAll(text).count(), "release and debug package names of the add-on")
    }

    @Test
    fun learnedWordsLiveInThePrivateFilesFolderThePageNames() {
        val source = file("app/src/main/kotlin/io/github/namanwtf/kaon/ime/KaonPrediction.kt").readText()
        assertTrue(
            Regex("filesDir(\\(context\\))?\\s*,\\s*\"${BackgroundFacts.LEARNED_FOLDER}\"").containsMatchIn(source),
            "the page says learned words are in the private folder '${BackgroundFacts.LEARNED_FOLDER}': update BackgroundFacts.LEARNED_FOLDER and the page if they moved",
        )
    }

    // ---- the page ----

    @Test
    fun thePageShowsEveryFactItIsMadeFrom() {
        rule.setContent { KaonTheme(UiThemeSpec(dark = true, dynamic = false, amoled = false)) { BackgroundScreen {} } }
        val shown = ArrayList<String>()
        fun expectText(res: Int, vararg args: Any) {
            val t = context.getString(res, *args)
            if (rule.onAllNodesWithTextCount(t) == 0) shown += t
        }
        for (p in BackgroundFacts.permissions) {
            expectText(p.title)
            expectText(p.what)
            if (rule.onAllNodesWithTextCount(p.name) == 0) shown += p.name
        }
        for (c in BackgroundFacts.components) { expectText(c.title); expectText(c.what) }
        for (n in BackgroundFacts.never) expectText(n.text)
        expectText(io.github.namanwtf.kaon.R.string.ui_bg_net_hosts, BackgroundFacts.updateHosts.joinToString(", "))
        assertTrue(shown.isEmpty(), "not on the page: $shown")
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(t: String) =
        onAllNodesWithText(t).fetchSemanticsNodes().size
}
