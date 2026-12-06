package io.github.namanwtf.kaon.ui

import java.io.File
import kotlin.test.assertTrue

/** Where the sources are: unit tests run in the app module's directory, the repository root is its parent. */
fun repoRoot(): File = File(".").absoluteFile.let { if (it.name == ".") it.parentFile else it }.let { if (File(it, "src/main").isDirectory) it.parentFile else it }

fun repoFile(path: String): File = File(repoRoot(), path).also { assertTrue(it.isFile, "missing ${it.path}: do the tests run in the module directory?") }

/**
 * [text] of a Kotlin source without its comments (line comments, block comments, which Kotlin lets nest, and KDoc) and with
 * string and character literals left exactly as they are: a slash-star inside a string does not start a comment, and
 * `// ...` inside a string is not a comment. Lines keep their count (a removed comment leaves its newlines).
 */
fun withoutKotlinComments(text: String): String {
    val out = StringBuilder(text.length)
    var i = 0
    val n = text.length
    while (i < n) {
        val c = text[i]
        when {
            text.startsWith("//", i) -> while (i < n && text[i] != '\n') i++
            text.startsWith("/*", i) -> {
                var depth = 0
                while (i < n) {
                    if (text.startsWith("/*", i)) { depth++; i += 2 }
                    else if (text.startsWith("*/", i)) { depth--; i += 2; if (depth == 0) break }
                    else { if (text[i] == '\n') out.append('\n'); i++ }
                }
            }
            text.startsWith("\"\"\"", i) -> {
                val end = text.indexOf("\"\"\"", i + 3).let { if (it < 0) n else it + 3 }
                out.append(text, i, end); i = end
            }
            c == '"' || c == '\'' -> {
                val start = i
                i++
                while (i < n && text[i] != c && text[i] != '\n') { if (text[i] == '\\') i++; i++ }
                i = minOf(i + 1, n)
                out.append(text, start, i)
            }
            else -> { out.append(c); i++ }
        }
    }
    return out.toString()
}
