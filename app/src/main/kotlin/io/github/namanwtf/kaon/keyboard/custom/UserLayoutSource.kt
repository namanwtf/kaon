package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.LayoutParser
import io.github.namanwtf.kaon.keyboard.LayoutSource

/** Where the files of the user's own layouts are: their ids, and the text of one ([LayoutFile]). */
interface CustomLayoutFiles {
    fun ids(): List<String>
    fun read(id: String): String?
}

/**
 * The built-in layouts ([builtIn], the app's assets) and the user's own ([custom]; null before the first unlock after a restart,
 * when they cannot be read). A custom layout is handed to `LayoutRepository` as layout text with its base layout's language,
 * script, direction and digits ([CustomLayoutCompiler]).
 *
 * A custom id whose layout cannot be used (deleted, not readable yet before the unlock, damaged, or no longer valid) reads as
 * its base layout under the custom id: the keyboard then types its base layout, in the same language, instead of falling back
 * to English or failing. With no custom layout ([custom] empty or null) this is exactly [builtIn].
 */
class UserLayoutSource(private val builtIn: LayoutSource, private val custom: CustomLayoutFiles?) : LayoutSource {
    override fun ids(): List<String> {
        val own = builtIn.ids()
        val files = custom ?: return own
        val mine = runCatching { files.ids() }.getOrDefault(emptyList())
            .filter { CustomLayoutIds.isCustom(it) && it !in own && CustomLayoutIds.baseOf(it) in own }
            .distinct().sorted()
        return if (mine.isEmpty()) own else own + mine
    }

    override fun read(id: String): String? {
        builtIn.read(id)?.let { return it }
        if (!CustomLayoutIds.isCustom(id)) return null
        val base = CustomLayoutIds.baseOf(id)
        val baseText = builtIn.read(base) ?: return null
        return custom?.let { render(id, base, baseText, it) } ?: baseText
    }

    private fun render(id: String, base: String, baseText: String, files: CustomLayoutFiles): String? {
        val text = runCatching { files.read(id) }.getOrNull() ?: return null
        val draft = (LayoutFile.parse(text) { it == base } as? LayoutFile.Result.Read)?.draft ?: return null
        val baseLayout = runCatching { LayoutParser.parse(base, baseText) }.getOrNull() ?: return null
        if (LayoutRules.validate(draft, baseLayout).isNotEmpty()) return null
        val out = CustomLayoutCompiler.layoutText(draft, baseLayout)
        return out.takeIf { runCatching { LayoutParser.parse(id, it) }.isSuccess }
    }
}
