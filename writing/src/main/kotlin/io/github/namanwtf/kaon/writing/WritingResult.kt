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
    private val ROLE_END = Regex("</?(?:assistant|user|system)>", RegexOption.IGNORE_CASE)

    /** The model saying the text needs nothing ("It is already correct."), instead of writing it again. */
    private val ALREADY = Regex(
        "\\b(?:(?:is|was|looks|seems) (?:already )?(?:correct|fine|right|perfect)|already correct|no (?:changes?|corrections?) " +
            "(?:are |is )?(?:needed|necessary|required))\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Whether the model answered that [original] needs no change instead of rewriting it (the panel says "Looks right"). */
    fun saysUnchanged(suggestion: String, original: String): Boolean =
        ALREADY.containsMatchIn(suggestion) && !ALREADY.containsMatchIn(original)

    /**
     * A first line that only introduces the answer: "Sure!", "Here is the rewritten text:", "Corrected version:"; [tail] is how
     * long the introduction may go on after its noun (*Check suggestions* off: 30, as it first came).
     */
    private fun preamble(tail: Int) = Regex(
        "^(?:(?:sure|okay|ok|certainly|of course|absolutely)\\b[^\\n]{0,40}?[.!:]\\s*\\n?\\s*)?" +
            "(?:(?:here(?:'s| is| are)|below is)\\b[^\\n:]{0,30}\\b(?:text|version|sentence|message|rewrite|correction|draft|" +
            "paragraph|result|one)s?\\b[^\\n:]{0," + tail + "}:\\s*|" +
            "(?:corrected|rewritten|revised|proofread|edited|improved|friendlier|formal|shorter|clearer|concise|updated|new)" +
            "(?: version| text| sentence| message)?\\s*:\\s*)",
        RegexOption.IGNORE_CASE,
    )

    private val PREAMBLE = preamble(70)
    private val PLAIN_PREAMBLE = preamble(30)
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

    /**
     * The suggestion for [original] from the model's [raw] answer, or null when nothing is left of it. [checked] false (*Check
     * suggestions* off): cleaned as Writing help first came (no role tag or half character cut, the shorter introduction).
     */
    fun clean(raw: String, original: String, checked: Boolean = true): String? {
        var s = raw.replace("\r\n", "\n").replace(SPECIAL, "")
        if (checked) {
            // a role's closing tag the model wrote as text ends the answer; a character cut off by the limit (half of an emoji) goes
            ROLE_END.find(s)?.let { s = s.substring(0, it.range.first) }
            s = s.trimEnd('\uFFFD')
        }
        s = s.trim()
        s = FENCE.replace(s, "").trim()
        s = TAG.replace(s, "").trim()
        // an afterword first (it may itself hold a colon), then the introduction
        AFTERWORD.find(s)?.let { s = s.substring(0, it.range.first).trim() }
        // (not when the text itself starts so: "Sure, see you at 5" stays)
        val o = original.trim()
        val preamble = if (checked) PREAMBLE else PLAIN_PREAMBLE
        if (preamble.find(o)?.range?.first != 0) preamble.find(s)?.let { if (it.range.first == 0) s = s.substring(it.range.last + 1).trim() }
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

    /**
     * Whether [suggestion] is a rewrite of [original] that may be shown, not one of the ways a small model goes wrong
     * (docs/WRITING_HELP.md, "What is never shown"): it translated the text into English, it wrote something else than a
     * correction for Proofread (it kept too few of the words), Shorter came back clearly longer or lost a hard detail (a number,
     * link, email address, name or emoji: [WritingDiff.lost]; its wording may go, that is what shortening is), it ran on far longer than the text,
     * it repeats itself (the same emoji or word over and over), it spoke as an assistant ("as a writing assistant", "please
     * provide the text"), it left a blank to fill in ("[Your Name]") or wrote markup (`<p>`) the text did not have. The panel
     * then says there is no suggestion, and Try again asks for another one.
     */
    fun plausible(style: WritingStyle, original: String, suggestion: String): Boolean {
        val a = words(original)
        val b = words(suggestion)
        if (b.isEmpty()) return false
        if (suggestion.length > original.length * 3 + 60) return false
        if (style == WritingStyle.SHORTER) {
            // longer by more than a fifth: it wrote more, not less (a word or a full stop more is let through)
            if (suggestion.length > original.length + original.length / 5 + 10) return false
            if (WritingDiff.lost(original, suggestion).isNotEmpty()) return false
        }
        if (REPEATS.containsMatchIn(suggestion) && !REPEATS.containsMatchIn(original)) return false
        if (PHRASE_REPEATS.containsMatchIn(suggestion) && !PHRASE_REPEATS.containsMatchIn(original)) return false
        for (r in NOT_THE_TEXT) if (r.containsMatchIn(suggestion) && !r.containsMatchIn(original)) return false
        // a text that is not English given back in English; Hinglish is not English: a Hinglish answer to it is a rewrite
        if (a.size >= 3 && english(a) < 0.12 && english(b) >= 0.25 && !stillHinglish(original, suggestion)) return false
        // Hindi in Devanagari stays in Devanagari, a text in Latin letters in them; Hinglish stays Hinglish
        if (WritingScript.scriptChanged(original, suggestion)) return false
        if (WritingScript.isHinglish(original) && WritingScript.hinglish(suggestion) < 0.1 && WritingScript.latinWords(suggestion) >= 3) return false
        // Formal and Friendlier are the text without its insults
        if ((style == WritingStyle.FORMAL || style == WritingStyle.FRIENDLIER) && WritingScript.insults(suggestion).isNotEmpty()) return false
        if (style == WritingStyle.PROOFREAD && a.size >= 3) {
            // a correction keeps most of the letters of the text, in the same pairs: typos fixed, not a new text
            val x = pairs(a.joinToString(" "))
            val y = pairs(b.joinToString(" "))
            var both = 0
            for ((k, n) in x) both += minOf(n, y[k] ?: 0)
            val all = x.values.sum()
            if (both * 2 < all || both * 4 < (all + y.values.sum())) return false
        }
        return true
    }

    /** Whether a Hinglish [original] came back as Hinglish: at least half as much of it as the text had. */
    private fun stillHinglish(original: String, suggestion: String): Boolean =
        WritingScript.isHinglish(original) && WritingScript.hinglish(suggestion) >= WritingScript.hinglish(original) / 2

    // (the marks too: Devanagari's vowel signs are marks, not letters)
    private val WORD = Regex("[\\p{L}\\p{M}\\p{N}'’]+")
    private fun words(s: String) = WORD.findAll(s.lowercase()).map { it.value.replace('’', '\'') }.toList()

    /** The model speaking as an assistant, a blank to fill in, markup: never a rewrite of a text that has none. */
    private val NOT_THE_TEXT = listOf(
        Regex(
            "\\bas (?:a|an|the|your) (?:writing |helpful |ai )?assistant\\b|\\bI'?m sorry for any confusion\\b|\\bplease provide the text\\b|" +
                "\\bI (?:don't|do not) have the ability\\b|\\bI'?m (?:here|ready) to (?:help|assist) you\\b|" +
                // the model answering the text as a chatbot would
                "\\bhow (?:can|may) I (?:help|assist)\\b|\\bI can help you\\b|\\bI'?m here (?:when|whenever|if) you need\\b|" +
                "\\byou'?re (?:very |most )?welcome\\b|" +
                // a refusal or a lecture instead of the rewrite of a rude text
                "\\bI (?:can(?:no|')t|am unable to|'m unable to|won't) (?:help|assist|rewrite|do|fulfil|comply)\\b|" +
                "\\b(?:it'?s|it is) (?:important|not appropriate|not okay|not ok) to\\b|\\b(?:respectful|appropriate) language\\b|" +
                "\\bplease (?:be respectful|avoid|refrain)\\b|" +
                // the instructions written back instead of the text
                "\\bHindi in Latin letters\\b|\\bstays? (?:in Devanagari|Hinglish)\\b|\\bthe rewritten text\\b|\\bnever translate it\\b|" +
                "\\b(?:warm(?:,| and) friendly|polite(?:,| and) formal) tone\\b|\\bthe text the user gives\\b|" +
                "^\\s*(?:Hinglish|Hindi|English|Formal|Friendly|Friendlier)(?: version| text)?\\s*:",
            RegexOption.IGNORE_CASE,
        ),
        Regex("\\[(?:your|recipient'?s?|name|company|date)\\b[^\\]\\n]{0,30}\\]", RegexOption.IGNORE_CASE),
        Regex("</?(?:p|strong|em|b|i|br|span|div|h[1-6])(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE),
    )

    /** The same emoji, sign or word five times in a row. */
    private val REPEATS = Regex("(\\S{1,12})(?:\\s?\\1){4,}")

    /** The same two to four words four times in a row (a model caught in a loop). */
    private val PHRASE_REPEATS = Regex("(\\S{1,20}(?:\\s+\\S{1,20}){1,3}?)(?:[,;.]?\\s+\\1){3,}")

    /** English's commonest small words: what a translation into English is made of. */
    private val ENGLISH = setOf(
        "the", "and", "is", "are", "you", "to", "of", "a", "i", "in", "it", "that", "for", "on", "be", "this", "with", "at", "have",
        "not", "can", "will", "we", "my", "your", "me", "because", "was", "do", "am", "i'm", "can't", "it's",
    )

    private fun english(w: List<String>): Double = w.count { it in ENGLISH }.toDouble() / w.size

    /** The pairs of letters of [s] and how often each comes. */
    private fun pairs(s: String): Map<String, Int> {
        val m = HashMap<String, Int>()
        for (i in 0 until s.length - 1) m.merge(s.substring(i, i + 2), 1, Int::plus)
        return m
    }

    /** Whether [suggestion] says the same as [original]: equal but for spaces at the ends and runs of spaces. */
    fun same(suggestion: String, original: String): Boolean = squash(suggestion) == squash(original)

    private fun squash(s: String) = s.trim().replace(Regex("[ \\t]+"), " ")
}
