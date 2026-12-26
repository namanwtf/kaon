package io.github.namanwtf.kaon.writing

/**
 * What the model wrote, made into the text the panel offers (docs/WRITING_HELP.md). Small models often wrap their answer:
 * "Here is the corrected text:", quotation marks, a code fence, the `<text>` tags of the prompt, or a note after it ("Note: I
 * changed …"). Those are taken off; what is left is the suggestion, or null when nothing usable is left.
 *
 * Only the wrapping goes: the words in between are the model's and are shown as they are, for the user to take or leave.
 */
object WritingResult {
    private val SPECIAL = Regex("<\\|[a-z_]{1,24}\\|>")
    private val FENCE = Regex("^```[a-zA-Z]*\\s*\\n?|\\n?```\\s*$")
    private val TAG = Regex("</?text>", RegexOption.IGNORE_CASE)

    /** A first line that only introduces the answer: "Sure!", "Here is the rewritten text:", "Corrected version:". */
    private val PREAMBLE = Regex(
        "^(?:(?:sure|okay|ok|certainly|of course|absolutely)\\b[^\\n]{0,40}?[.!:]\\s*\\n?\\s*)?" +
            "(?:(?:here(?:'s| is| are)|below is)\\b[^\\n:]{0,30}\\b(?:text|version|sentence|message|rewrite|correction|draft|" +
            "paragraph|result|one)s?\\b[^\\n:]{0,30}:\\s*|" +
            "(?:corrected|rewritten|revised|proofread|edited|improved|friendlier|formal|shorter|clearer|concise|updated|new)" +
            "(?: version| text| sentence| message)?\\s*:\\s*)",
        RegexOption.IGNORE_CASE,
    )
    private val ONLY_ACK = Regex("^(?:sure|okay|ok|certainly|of course|absolutely)[.!]?\\s*(?:\\n|$)", RegexOption.IGNORE_CASE)

    private val ACK_WORD = Regex("^(?:sure|okay|ok|certainly|of course|absolutely)\\b", RegexOption.IGNORE_CASE)

    /** A paragraph after the answer that talks about it: "Note: …", "I corrected …", "Changes made: …". */
    private val AFTERWORD = Regex(
        "\\n\\s*\\n\\s*(?:\\(?note\\b|explanation\\b|changes\\b|corrections\\b|i (?:have |'ve )?(?:changed|made|corrected|fixed|" +
            "rewrote|replaced|removed|added|kept)|the (?:original |)(?:text|sentence|message) (?:is|was|has)|" +
            "this (?:version|rewrite)|let me know)",
        RegexOption.IGNORE_CASE,
    )

    private val QUOTES = listOf("\"" to "\"", "“" to "”", "'" to "'", "‘" to "’", "«" to "»")

    /** The suggestion for [original] from the model's [raw] answer, or null when nothing is left of it. */
    fun clean(raw: String, original: String): String? {
        var s = raw.replace("\r\n", "\n").replace(SPECIAL, "")
        s = s.trim()
        s = FENCE.replace(s, "").trim()
        s = TAG.replace(s, "").trim()
        // an afterword first (it may itself hold a colon), then the introduction
        AFTERWORD.find(s)?.let { s = s.substring(0, it.range.first).trim() }
        // (not when the text itself starts so: "Sure, see you at 5" stays)
        val o = original.trim()
        if (PREAMBLE.find(o)?.range?.first != 0) PREAMBLE.find(s)?.let { if (it.range.first == 0) s = s.substring(it.range.last + 1).trim() }
        if (ONLY_ACK.find(o)?.range?.first != 0 && !ACK_WORD.containsMatchIn(o)) {
            ONLY_ACK.find(s)?.let { if (it.range.first == 0) s = s.substring(it.range.last + 1).trim() }
        }
        s = TAG.replace(s, "").trim()
        s = unquote(s, original.trim())
        return s.takeIf { it.isNotBlank() }
    }

    /** Quotation marks around the whole answer go, unless the text itself was quoted so. */
    private fun unquote(s: String, original: String): String {
        for ((open, close) in QUOTES) {
            if (s.length >= 2 && s.startsWith(open) && s.endsWith(close) && !(original.startsWith(open) && original.endsWith(close))) {
                val inner = s.substring(open.length, s.length - close.length)
                // only one pair around everything, not "a" and "b" at both ends
                if (!inner.contains(close)) return inner.trim()
            }
        }
        return s
    }

    /** Whether [suggestion] says the same as [original]: equal but for spaces at the ends and runs of spaces. */
    fun same(suggestion: String, original: String): Boolean = squash(suggestion) == squash(original)

    private fun squash(s: String) = s.trim().replace(Regex("[ \\t]+"), " ")
}
