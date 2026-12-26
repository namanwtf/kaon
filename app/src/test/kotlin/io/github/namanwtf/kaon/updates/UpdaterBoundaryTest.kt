package io.github.namanwtf.kaon.updates

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A file-level reference graph of Kotlin sources: file A refers to file B when A mentions (outside comments) a name that B
 * declares at the top level (a class, object, interface, typealias, function or property), in any package. This
 * over-approximates (a name two files declare links to both) and under-approximates only what is never written down.
 */
internal class SourceGraph(files: Map<String, String>) {
    private val tokens: Map<String, Set<String>> = files.mapValues { (_, text) ->
        Regex("""[A-Za-z_]\w*""").findAll(stripComments(text)).map { it.value }.toSet()
    }
    private val declaredBy: Map<String, List<String>> = files.entries
        .flatMap { (path, text) -> TOP_LEVEL.findAll(stripComments(text)).map { it.groupValues[2] to path }.toList() }
        .groupBy({ it.first }, { it.second })

    fun refs(path: String): Set<String> =
        tokens.getValue(path).flatMap { declaredBy[it].orEmpty() }.filter { it != path }.toSet()

    /** One chain per sink file that [roots] reach (through files not in [allow]), each starting at a root. */
    fun chains(roots: Collection<String>, isSink: (String) -> Boolean, allow: Set<String> = emptySet()): List<List<String>> {
        val parent = HashMap<String, String?>()
        roots.forEach { parent[it] = null }
        val queue = ArrayDeque(roots.sorted())
        val found = ArrayList<List<String>>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (next in refs(cur).sorted()) {
                if (next in parent || next in allow) continue
                parent[next] = cur
                if (isSink(next)) {
                    val chain = ArrayList<String>().apply { add(next) }
                    while (parent[chain.last()] != null) chain.add(parent[chain.last()]!!)
                    found.add(chain.reversed())
                } else queue.addLast(next)
            }
        }
        return found
    }

    companion object {
        private val TOP_LEVEL = Regex(
            """(?m)^((?:(?:public|internal|private|protected|data|sealed|enum|abstract|open|inline|value|annotation|const|lateinit|suspend|fun|expect|actual)\s+)*(?:class|object|interface|typealias|fun|val|var))\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?(\w+)"""
        )

        fun stripComments(text: String) = text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ").replace(Regex("""//[^\n]*"""), " ")
    }
}

/**
 * The keyboard process must never touch the network: only the settings screens (package `ui`) and the glue (`updates`) may
 * refer to the updater. This scans the app's sources for any other package that does, and then follows the references
 * through every helper file (the transitive closure of a file-level reference graph) from the keyboard's packages to the
 * updater, the glue and the Updates screen, so that a helper in between does not hide the way. A source scan cannot see what
 * a name only implies (a member reached through type inference); tools/privacy_check.py walks the same closure over the
 * finished APK's classes, where nothing is implied, and also catches what a source scan cannot, such as a dependency that was
 * pulled in. The network classes themselves are checked by :updater's NetworkIsolationTest.
 */
class UpdaterBoundaryTest {
    private val root = File("src/main/kotlin/io/github/namanwtf/kaon")
    private val mayUseUpdater = setOf("ui", "updates")

    private fun sources() = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    private fun topPackage(f: File) = f.relativeTo(root).path.substringBefore(File.separatorChar, missingDelimiterValue = "")

    @Test
    fun onlyTheSettingsAndTheGlueReferToTheUpdater() {
        val files = sources()
        assertTrue(files.size > 50, "the scan found only ${files.size} files: is the working directory the module's?")
        val hits = files.filter { topPackage(it) !in mayUseUpdater }
            .filter { Regex("""\bkaon\.updat(er|es)\b|\bUpdateController\b|\bUpdatesHost\b|\bUpdateEngine\b|\bUpdateTarget\b|\bUpdateContext\b|\bSessionInstallerGateway\b|\bVoiceAddonCards\b""").containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).path }
        assertTrue(hits.isEmpty(), "these sources outside ui/ and updates/ refer to the updater: $hits")
    }

    @Test
    fun theKeyboardServiceAndItsHelpersDoNotCall_IntoTheSettingsPackages() {
        // the service pulls in everything it uses transitively; none of it may be in the update glue or the screens
        val service = File(root, "ime/KaonInputMethodService.kt").readText()
        assertTrue(!service.contains("kaon.updat") && !service.contains("kaon.ui."), "the keyboard service refers to the updater or the screens")
        val imports = sources().filter { topPackage(it) in setOf("ime", "keyboard", "gesture", "dictation", "settings", "spell") }
            .flatMap { f -> Regex("""^import (io\.github\.namanwtf\.kaon\.\S+)""", RegexOption.MULTILINE).findAll(f.readText()).map { f.name to it.groupValues[1] } }
            .filter { (_, imp) -> imp.startsWith("io.github.namanwtf.kaon.updat") }
        assertTrue(imports.isEmpty(), "imports of the updater from the keyboard's packages: $imports")
    }

    private val keyboardPackages = setOf("ime", "keyboard", "gesture", "dictation", "settings", "spell")
    private fun isForbiddenForTheKeyboard(path: String) =
        topPackage(File(root, path)) == "updates" || path.endsWith("UpdatesHost.kt") || path.endsWith("UpdatesScreen.kt") ||
            path.endsWith("VoiceAddonCard.kt") // the add-on's download card: it holds the updater's host interface

    private fun graphOfTheApp() = SourceGraph(sources().associate { it.relativeTo(root).path to it.readText() })

    @Test
    fun theKeyboardReachesTheUpdaterByNoChainOfHelpers() {
        val graph = graphOfTheApp()
        val roots = sources().map { it.relativeTo(root).path }.filter { it.substringBefore(File.separatorChar) in keyboardPackages }
        assertTrue(roots.size > 30, "found only ${roots.size} keyboard files: is the working directory the module's?")
        val chains = graph.chains(roots, ::isForbiddenForTheKeyboard)
        assertTrue(chains.isEmpty(), "the keyboard reaches the updater through helpers: " + chains.joinToString("; ") { it.joinToString(" -> ") })
    }

    @Test
    fun theChainWalkFindsAOneHopHelperAndALongerChain() {
        // the case a direct-reference check misses: ime/TextUtil calls ui/state/ProbeHook, which calls the update glue
        val files = mapOf(
            "ime/KaonInputMethodService.kt" to "class KaonInputMethodService { fun go() { TextUtil.tidy() } }",
            "ime/TextUtil.kt" to "object TextUtil { fun tidy() { ProbeHook.run() } }",
            "ui/state/ProbeHook.kt" to "object ProbeHook { fun run() { UpdateController.get() } }",
            "updates/UpdateController.kt" to "class UpdateController { companion object { fun get() = 1 } }",
            "ui/state/Unrelated.kt" to "class Unrelated",
        )
        val sink = { path: String -> path.startsWith("updates/") }
        assertEquals(
            listOf(listOf("ime/TextUtil.kt", "ui/state/ProbeHook.kt", "updates/UpdateController.kt")),
            SourceGraph(files).chains(listOf("ime/TextUtil.kt"), sink),
        )
        assertEquals(
            listOf(listOf("ime/KaonInputMethodService.kt", "ime/TextUtil.kt", "ui/state/ProbeHook.kt", "updates/UpdateController.kt")),
            SourceGraph(files).chains(listOf("ime/KaonInputMethodService.kt"), sink),
        )
        // a helper that is explicitly allowed stops the walk there (and so must be reviewed)
        assertTrue(SourceGraph(files).chains(listOf("ime/TextUtil.kt"), { it.startsWith("updates/") }, allow = setOf("ui/state/ProbeHook.kt")).isEmpty())
        // a comment that only mentions the name is not a reference
        val commented = files + ("ui/state/ProbeHook.kt" to "// UpdateController is not used here\nobject ProbeHook { fun run() {} }")
        assertTrue(SourceGraph(commented).chains(listOf("ime/TextUtil.kt"), { it.startsWith("updates/") }).isEmpty())
    }

    @Test
    fun theSettingsActivityGivesTheGateItsLaunchActionAndWhetherItWasRestored() {
        // the gate itself is tested in UpdateControllerTest; this pins that the activity feeds it the real values
        val activity = File(root, "ui/SettingsActivity.kt").readText()
        assertTrue(
            Regex("""checkOnOpenIfEnabled\(\s*intent\?\.action\s*,\s*restored\s*=\s*savedInstanceState\s*!=\s*null\s*\)""").containsMatchIn(activity),
            "SettingsActivity must call checkOnOpenIfEnabled(intent?.action, restored = savedInstanceState != null)",
        )
    }

    @Test
    fun theUpdaterIsNeverStartedByTheApplicationOrABootPath() {
        // no Application subclass, no receiver, no service, no provider of our own besides the ones the privacy check lists
        val manifest = File("src/main/AndroidManifest.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertTrue(!manifest.contains("android:name=\".App") && !Regex("""<application[^>]*android:name=""").containsMatchIn(manifest), "an Application class is declared")
        assertTrue(!manifest.contains("<receiver") && !manifest.contains("BOOT_COMPLETED"), "a receiver or boot hook is declared")
        val services = Regex("""<service\s+android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue(
            services == listOf(".ime.KaonInputMethodService", ".spell.KaonSpellCheckerService", ".translation.TranslationService", ".writing.WritingService"),
            "only the input method service, the spell checker, the translator and writing help (both bound by the keyboard only): $services",
        )
        assertTrue(!manifest.contains("WorkManager") && !manifest.contains("JobService") && !manifest.contains("FOREGROUND_SERVICE") && !manifest.contains("WAKE_LOCK"))
        assertTrue(!manifest.contains("ACCESS_NETWORK_STATE") && !manifest.contains("ACCESS_WIFI_STATE"))
    }
}
