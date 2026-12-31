package io.github.namanwtf.kaon.writing

/**
 * What a suggestion changed (docs/WRITING_HELP.md, "Show what changed"): the parts of the suggestion that are not in the text,
 * word by word, for the panel to mark, and what the text had that the suggestion lost (a number, a link, an address, an emoji,
 * a name), for it to warn about. Pure and small: a text is at most [WritingHelper.MAX_CHARS] characters, some 200 words.
 */
object WritingDiff {
    /** A word with the punctuation it is written with: "tonight?" and "tonite" are two different ones. */
    private val TOKEN = Regex("\\S+")

    /** The ranges of [suggestion] that are new or changed against [original] (words only, joined across one space). */
    fun changes(original: String, suggestion: String): List<IntRange> {
        val a = TOKEN.findAll(original).map { it.value }.toList()
        val bm = TOKEN.findAll(suggestion).toList()
        val b = bm.map { it.value }
        if (a.size * b.size > MAX_CELLS) return if (original == suggestion) emptyList() else listOf(suggestion.indices)
        // the longest common subsequence of the two, by tokens (a table of at most ~200 × 250 entries)
        val n = a.size
        val m = b.size
        val t = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            t[i][j] = if (a[i] == b[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
        }
        val out = ArrayList<IntRange>()
        var i = 0
        var j = 0
        while (j < m) {
            if (i < n && a[i] == b[j]) {
                i++
                j++
            } else if (i < n && t[i + 1][j] >= t[i][j + 1]) {
                i++
            } else {
                val r = bm[j].range
                val last = out.lastOrNull()
                // one mark for a run of changed words, across the space between them
                if (last != null && suggestion.substring(last.last + 1, r.first).isBlank()) out[out.size - 1] = last.first..r.last else out += r
                j++
            }
        }
        return out
    }

    private val KEPT = Regex(
        "https?://\\S+|[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+|\\+?\\d[\\d ,.:/-]*\\d|\\d|" +
            "[\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]|(?<=[\\p{L}\\p{N},;] )\\p{Lu}[\\p{Ll}\\p{Lu}'’-]+",
    )

    /**
     * What [original] has that [suggestion] lost: links, email addresses, numbers (dates, times, prices, phone numbers),
     * emoji and names (a capitalised word inside a sentence that is not a word of Hinglish or a way to address someone:
     * [WritingScript.notAName]), each as the text wrote it. Empty: nothing was lost.
     */
    fun lost(original: String, suggestion: String): List<String> {
        val have = suggestion.replace('\u00a0', ' ')
        return KEPT.findAll(original.replace('\u00a0', ' ')).map { it.value.trimEnd('.', ',', ':', '/', '-') }
            .filter { it.isNotEmpty() && !have.contains(it) && !(it[0].isLetter() && have.contains(it, ignoreCase = true)) }
            // "Bhai", "Yaar", "Kal" with a capital are words of a Hinglish text, "Sir" a way to address: not names
            .filter { !(it[0].isLetter() && WritingScript.notAName(it)) }
            .distinct().take(3).toList()
    }

    private const val MAX_CELLS = 120_000
}
