package io.github.namanwtf.kaon

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The release build is minified (R8) and its resources are shrunk, and the debug build the unit and emulator tests use is
 * neither. Code that finds things by NAME at run time works in debug and breaks in release, so the shipped sources must not
 * do it unless someone adds a keep rule (app/proguard-rules.pro, and a res/raw/keep.xml for resources) together with an
 * entry here. The emulator job "minified" (tools/ci/minified_smoke.sh) runs the real minified build; this is the cheap
 * check that runs in seconds.
 */
class MinifiedBuildRulesTest {

    /** Source patterns that look things up by name, each with the sources allowed to use it (none today). */
    private val byNameLookups = mapOf(
        Regex("""\bgetIdentifier\s*\(""") to emptySet<String>(),
        Regex("""\bClass\s*\.\s*forName\s*\(""") to emptySet(),
        Regex("""\bServiceLoader\b""") to emptySet(),
        Regex("""\.getDeclared(Field|Method|Constructor)s?\s*\(""") to emptySet(),
        Regex("""\bjavaClass\.(getMethod|getField)\b""") to emptySet(),
        Regex("""\benumValueOf\s*[<(]""") to emptySet(),
    )

    private fun sources(): List<File> {
        val roots = listOf("src/main", "../voiceclient/src/main", "../updater/src/main", "../prediction/src/main", "../swipe/src/main", "../gestures/src/main")
        return roots.map { File(it) }.filter { it.isDirectory }
            .flatMap { it.walkTopDown().filter { f -> f.isFile && (f.extension == "kt" || f.extension == "java") }.toList() }
    }

    @Test
    fun theShippedSourcesLookNothingUpByName() {
        val files = sources()
        assertTrue(files.size > 50, "the scan found only ${files.size} sources: is the working directory the module's?")
        val hits = ArrayList<String>()
        for (f in files) {
            val text = f.readText()
            for ((pattern, allowed) in byNameLookups) {
                if (f.name in allowed) continue
                pattern.findAll(text).forEach { m ->
                    val line = text.substring(0, m.range.first).count { it == '\n' } + 1
                    hits += "${f.path}:$line uses ${m.value.trim()}"
                }
            }
        }
        assertTrue(
            hits.isEmpty(),
            "Name based lookups break in the minified release build (R8 renames and removes, the resource shrinker removes " +
                "resources only referenced by name). Add a keep rule and allow the file here, or avoid the lookup:\n" +
                hits.joinToString("\n"),
        )
    }

    @Test
    fun theKeepFileKeepsTheNativeBridgeOfTheSwipeModel() {
        val rules = File("proguard-rules.pro").readText()
        assertTrue(Regex("""-keep\s+class\s+ai\.onnxruntime\.\*\*""").containsMatchIn(rules), "ONNX Runtime's native code finds its Java classes by name")
    }
}
