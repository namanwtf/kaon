package io.github.namanwtf.kaon.prediction

/**
 * Chat shorthand ("gng", "rn", "idk", Hinglish "nhi", "kr") and the full forms it stands for ("going", "right now", "I don't
 * know", "nahi", "kar"), per dictionary language. Read from a small text file the app ships (`assets/shorthand/shorthand.txt`):
 *
 *     # comment
 *     [en]                          a section: the dictionary language of the lines below
 *     gng = going                   shorthand = full form
 *     ur = your | you're            several full forms, best first
 *     lol = -                       kept as typed, nothing offered
 *     [hi-latn < en]                a section that also takes every entry of another section (its own entries win)
 *
 * Keys are lower case letters and apostrophes; a full form is one or more words. Lines that do not parse are skipped. With
 * "Leave chat shorthand as you type it" on, a typed word that is a key is never auto-corrected into another word, and its full
 * forms are offered on the bar ([PredictionEngine.withHabits]).
 */
class Shorthand private constructor(private val table: Map<String, Map<String, List<String>>>) {

    /** The full forms of [word] (any case, either apostrophe) in [language], best first; null if it is not shorthand there. */
    fun fullForms(language: String, word: String): List<String>? {
        val t = table[language] ?: return null
        if (word.isEmpty() || word.length > MAX_KEY) return null
        return t[word.replace('’', '\'').lowercase(java.util.Locale.ROOT)]
    }

    /** Every entry of [language]: shorthand to its full forms. */
    fun entries(language: String): Map<String, List<String>> = table[language].orEmpty()

    /** The languages that have shorthand. */
    val languages: Set<String> get() = table.keys

    companion object {
        /** No shorthand at all. */
        val NONE = Shorthand(emptyMap())

        private const val MAX_KEY = 16
        private const val MAX_LINES = 5_000

        /** Parses the file described above. Never throws: a damaged file gives what could be read. */
        fun parse(text: String): Shorthand {
            val own = LinkedHashMap<String, LinkedHashMap<String, List<String>>>()
            val parents = HashMap<String, String>()
            var section: LinkedHashMap<String, List<String>>? = null
            for ((n, raw) in text.lineSequence().withIndex()) {
                if (n > MAX_LINES) break
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (line.startsWith('[') && line.endsWith(']')) {
                    val spec = line.substring(1, line.length - 1)
                    val name = spec.substringBefore('<').trim()
                    val parent = spec.substringAfter('<', "").trim()
                    if (name.isEmpty()) { section = null; continue }
                    section = own.getOrPut(name) { LinkedHashMap() }
                    if (parent.isNotEmpty()) parents[name] = parent
                    continue
                }
                val s = section ?: continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim().replace('’', '\'').lowercase(java.util.Locale.ROOT)
                if (key.isEmpty() || key.length > MAX_KEY || key.any { !(it.isLetter() || it == '\'') }) continue
                val forms = line.substring(eq + 1).split('|').map { it.trim() }.filter { it.isNotEmpty() }
                if (forms == listOf("-")) s[key] = emptyList() else if (forms.isNotEmpty()) s[key] = forms
            }
            val out = HashMap<String, Map<String, List<String>>>()
            for ((name, entries) in own) {
                val merged = LinkedHashMap<String, List<String>>()
                var p = parents[name]
                val seen = HashSet<String>()
                val chain = ArrayList<String>()
                while (p != null && seen.add(p)) {
                    chain += p
                    p = parents[p]
                }
                for (c in chain.asReversed()) own[c]?.let { merged.putAll(it) }
                merged.putAll(entries)
                out[name] = merged
            }
            return Shorthand(out)
        }
    }
}
