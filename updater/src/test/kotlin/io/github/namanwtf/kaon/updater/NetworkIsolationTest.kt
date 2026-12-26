package io.github.namanwtf.kaon.updater

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The keyboard may go online only when the user taps "Check for updates" (docs/UPDATES.md), and only through this module.
 * This test fails the build when network code appears anywhere else: any source file of any module (the keyboard, the
 * prediction, swipe, gesture and voice modules, the add-on), or an INTERNET permission outside the keyboard's own manifest.
 * tools/privacy_check.py checks the same on the finished APKs (the permissions and, in the dex, which classes reach network
 * classes), and the app has a test that the keyboard service cannot reach this module.
 */
class NetworkIsolationTest {
    private val root = File(System.getProperty("kaon.rootDir") ?: error("kaon.rootDir is not set (see updater/build.gradle.kts)"))

    /** Everything that can open a connection or run a download, from the JDK, Android or the usual libraries. Built from pieces so this file does not match itself. */
    private val networkTokens: List<Regex> = listOf(
        "java" + "\\.net\\b", "javax" + "\\.net\\b", "HttpURL" + "Connection", "HttpsURL" + "Connection", "\\bURL" + "Connection\\b",
        "okht" + "tp", "retro" + "fit", "\\bkt" + "or\\b", "\\bVol" + "ley\\b", "android" + "\\.net\\.http", "android" + "\\.net\\.wifi",
        "Connectivity" + "Manager", "android" + "\\.net\\.Network\\b", "Download" + "Manager", "\\bWeb" + "View\\b", "\\bSock" + "et\\b",
        "ServerSock" + "et", "DatagramSock" + "et", "java\\.nio\\.channels\\.\\w*Sock" + "et", "Process" + "Builder", "Runtime\\.getRuntime\\(\\)\\.ex" + "ec",
    ).map { Regex(it) }

    private fun modules(): List<File> =
        root.listFiles().orEmpty().filter { File(it, "build.gradle.kts").isFile && File(it, "src").isDirectory }.sortedBy { it.name }

    private fun sources(dir: File, vararg extensions: String): List<File> =
        dir.walkTopDown().onEnter { it.name != "build" && it.name != "cpp" }.filter { it.isFile && it.extension in extensions }.toList()

    @Test
    fun theScanSeesTheModules() {
        val names = modules().map { it.name }
        assertTrue(names.containsAll(listOf("app", "updater", "prediction", "swipe", "gestures", "voice", "voiceclient", "voicecleanup")), "modules found: $names")
        assertTrue(sources(File(root, "app/src"), "kt").size > 50)
    }

    @Test
    fun noNetworkClassIsReferencedOutsideTheUpdaterModule() {
        val hits = ArrayList<String>()
        for (module in modules().filter { it.name != "updater" }) {
            for (f in sources(File(module, "src"), "kt", "java")) {
                val text = f.readText()
                for (token in networkTokens) {
                    token.find(text)?.let { m ->
                        hits += "${f.relativeTo(root)}:${text.substring(0, m.range.first).count { it == '\n' } + 1} uses ${m.value}"
                    }
                }
            }
        }
        assertTrue(hits.isEmpty(), "Network code belongs in :updater only (and is reached by the settings screens only):\n" + hits.joinToString("\n"))
    }

    @Test
    fun noNativeCodeOpensSockets() {
        val hits = root.walkTopDown().onEnter { it.name != "build" && it.name != "third_party" && it.name != ".git" }
            .filter { it.isFile && it.extension in setOf("c", "cc", "cpp", "h", "hpp") && "src" in it.path }
            .filter { f -> Regex("""<sys/socket\.h>|<netinet/|<arpa/inet\.h>|<netdb\.h>|\bgetaddrinfo\b""").containsMatchIn(f.readText()) }
            .map { it.relativeTo(root).path }.toList()
        assertTrue(hits.isEmpty(), "native sources use sockets: $hits")
    }

    @Test
    fun onlyTheKeyboardsMainManifestDeclaresInternet() {
        val manifests = root.walkTopDown().onEnter { it.name != "build" && it.name != "third_party" && it.name != ".git" }
            .filter { it.name == "AndroidManifest.xml" }.toList()
        assertTrue(manifests.size >= 4, "manifests found: $manifests")
        val network = Regex("""android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE|CHANGE_NETWORK_STATE|CHANGE_WIFI_STATE)""")
        val installer = Regex("""android\.permission\.(REQUEST_INSTALL_PACKAGES|INSTALL_PACKAGES|REQUEST_DELETE_PACKAGES)""")
        val hits = ArrayList<String>()
        for (m in manifests) {
            val rel = m.relativeTo(root).path.replace(File.separatorChar, '/')
            val text = m.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
                // the offline edition's overlay (app/src/offline) only removes the two permissions: a removal declares nothing
                .replace(Regex("""<uses-permission\b[^>]*tools:node="remove"[^>]*/>"""), "")
            for (p in network.findAll(text)) {
                // the keyboard's main manifest declares exactly INTERNET (the user-tapped update check); no network state
                if (!(rel == "app/src/main/AndroidManifest.xml" && p.groupValues[1] == "INTERNET")) hits += "$rel declares ${p.value}"
            }
            for (p in installer.findAll(text)) {
                if (!(rel == "app/src/main/AndroidManifest.xml" && p.groupValues[1] == "REQUEST_INSTALL_PACKAGES")) hits += "$rel declares ${p.value}"
            }
        }
        assertTrue(hits.isEmpty(), hits.joinToString("\n"))
    }

    @Test
    fun theOfflineEditionRemovesBothNetworkPermissions() {
        val text = File(root, "app/src/offline/AndroidManifest.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        for (p in listOf("INTERNET", "REQUEST_INSTALL_PACKAGES")) {
            assertTrue(
                Regex("""<uses-permission\s+android:name="android\.permission\.$p"\s+tools:node="remove"\s*/>""").containsMatchIn(text),
                "app/src/offline/AndroidManifest.xml must remove $p",
            )
        }
    }

    @Test
    fun onlyTheAppDependsOnTheUpdaterAndTheUpdaterDependsOnNoModule() {
        val hits = ArrayList<String>()
        for (module in modules()) {
            val text = File(module, "build.gradle.kts").readText()
            if (module.name != "app" && module.name != "updater" && Regex("""project\(\s*":updater"\s*\)""").containsMatchIn(text)) hits += "${module.name} depends on :updater"
            if (module.name == "updater" && Regex("""project\(\s*":""").containsMatchIn(text)) hits += ":updater depends on another module"
        }
        assertTrue(hits.isEmpty(), hits.joinToString("\n"))
    }
}
