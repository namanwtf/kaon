package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.prediction.neighboursFromRows
import java.io.File

/**
 * Replay of how the keyboard learns the names and places one person types (the user dictionary, through the real
 * [KdicSuggestionProvider] and its learning calls): the first 60 % of `learn_names_en.txt` is typed and learned from, the rest is
 * held out and asked about, the way the keyboard asks. Sentences start with a capital, as automatic capitalisation types them.
 *
 *  - completion: with the first two letters of a name typed in lower case, the name is offered with its capital;
 *  - after a name word: with nothing typed after "hi", "with", "to"... (see [NAME_WORDS]) the name that follows is among the
 *    strip's three words; and how often the strip's three words hold the next word at all after those words (all words, not only
 *    names: a name must not push out what usually comes there);
 *  - slip: the name typed with one neighbouring key wrong becomes the name (auto-correction or first suggestion);
 *  - kept: the name typed right, in lower case, is never auto-corrected into another word;
 *  - chat words: learned words that are not names but often start a sentence ("yaar", "acha"; see [CHAT_WORDS]) are offered
 *    in lower case in the middle of a sentence, with their first three letters typed;
 *  - phrases: after the first two words of a phrase seen at least twice in the learned part, the third is among the three words.
 */
object LearnedNamesReplay {
    val NAMES = setOf("naman", "riya", "kabir", "meera", "ishaan", "zoya", "tanvi", "pune", "bandra", "koramangala", "lonavala", "indiranagar")
    var DEBUG = false
    val CHAT_WORDS = setOf("yaar", "acha", "arre", "haan")
    val NAME_WORDS = setOf("hi", "hey", "with", "to", "thanks", "call", "tell", "ask", "text", "and", "meet", "meeting")

    class Token(val word: String, val previous: List<String>)

    fun sentences(): List<List<String>> {
        val f = listOf("src/test/resources/learn_names_en.txt", "app/src/test/resources/learn_names_en.txt").map(::File).first { it.isFile }
        val word = Regex("[A-Za-z]+(?:'[A-Za-z]+)?")
        val out = ArrayList<List<String>>()
        for (line in f.readLines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            for (part in line.split(Regex("[.!?]+"))) {
                val ws = word.findAll(part).map { it.value }.toMutableList()
                if (ws.isEmpty()) continue
                ws[0] = ws[0].replaceFirstChar { it.uppercaseChar() } // automatic capitalisation
                out += ws
            }
        }
        return out
    }

    class Result {
        var completion = 0; var completionHit = 0
        var nameNext = 0; var nameNextHit = 0
        var afterNameWord = 0; var afterNameWordHit = 0
        var allNext = 0; var allNextHit = 0
        var slip = 0; var slipFixed = 0
        var kept = 0; var keptWrong = 0
        var lowerWords = 0; var lowerWordsRight = 0
        var phrase = 0; var phraseHit = 0

        override fun toString(): String =
            "completion with capital %d/%d, name after a name word %d/%d, next word after name words %d/%d (all positions %d/%d), slip to name %d/%d, name auto-corrected away %d/%d, chat words in lower case mid-sentence %d/%d, phrase third word %d/%d"
                .format(completionHit, completion, nameNextHit, nameNext, afterNameWordHit, afterNameWord, allNextHit, allNext, slipFixed, slip, keptWrong, kept, lowerWordsRight, lowerWords, phraseHit, phrase)
    }

    private val qwerty = neighboursFromRows(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), listOf(0f, 0.25f, 0.75f))

    /** One neighbouring key wrong in the middle of [word] (lower case), deterministic. */
    fun slip(word: String): String {
        val i = word.length / 2
        val n = qwerty.of(word[i]).filter { it.isLetter() }.sorted()
        return word.substring(0, i) + n[word.length % n.size] + word.substring(i + 1)
    }

    fun run(provider: SuggestionProvider, learnNames: Boolean): Result {
        val all = sentences()
        val cut = all.size * 6 / 10
        provider.onLearnNames(learnNames)
        provider.onInputStarted("en_qwerty", false)
        provider.suggest(SuggestionRequest("", emptyList(), "en_qwerty", "en-US", 3, false, true)) // as the keyboard does when a field starts
        provider.onLetterKeys(PredictionTestSupport.keys())
        // learn: every word as the keyboard reports it when the word is finished
        val trigramsSeen = HashMap<String, Int>()
        for (s in all.subList(0, cut)) {
            for ((i, w) in s.withIndex()) {
                provider.onWordCommitted(w, if (i == 0) null else s[i - 1], "en_qwerty")
                if (i >= 2) trigramsSeen.merge("${s[i - 2].lowercase()} ${s[i - 1].lowercase()} ${w.lowercase()}", 1, Int::plus)
            }
        }
        val r = Result()
        fun req(composing: String, prev: List<String>, autoCorrect: Boolean = true) =
            SuggestionRequest(composing, prev, "en_qwerty", "en-US", 3, false, autoCorrect)
        for (s in all.subList(cut, all.size)) {
            for ((i, w) in s.withIndex()) {
                val prev = s.subList(maxOf(0, i - 2), i)
                val lw = w.lowercase()
                val capital = lw.replaceFirstChar { it.uppercaseChar() }
                if (lw in NAMES) {
                    r.completion++
                    val c = provider.suggest(req(lw.take(2), prev)).filter { it.kind != CandidateKind.TYPED }.map { it.text }
                    if (capital in c) r.completionHit++
                    r.slip++
                    val sc = provider.suggest(req(slip(lw), prev))
                    val fixed = sc.firstOrNull { it.autoCorrect }?.text ?: sc.firstOrNull { it.kind != CandidateKind.TYPED }?.text
                    if (fixed == capital) r.slipFixed++
                    r.kept++
                    val kc = provider.suggest(req(lw, prev)).firstOrNull { it.autoCorrect }
                    if (kc != null && !kc.text.equals(lw, ignoreCase = true)) r.keptWrong++
                }
                if (i > 0) {
                    val next = provider.suggest(req("", prev)).map { it.text }
                    r.allNext++
                    if (next.any { it.equals(w, ignoreCase = true) }) r.allNextHit++
                    if (s[i - 1].lowercase() in NAME_WORDS) {
                        r.afterNameWord++
                        if (next.any { it.equals(w, ignoreCase = true) }) r.afterNameWordHit++
                        if (lw in NAMES) {
                            r.nameNext++
                            if (capital in next) r.nameNextHit++
                        }
                    }
                    if (i >= 2 && (trigramsSeen["${s[i - 2].lowercase()} ${s[i - 1].lowercase()} $lw"] ?: 0) >= 2) {
                        r.phrase++
                        if (next.any { it.equals(w, ignoreCase = true) }) r.phraseHit++
                    }
                }
            }
        }
        // the chat words, asked in the middle of a sentence ("so ya..."), whatever their place in the held-out text
        for (lw in CHAT_WORDS.sorted()) for (p in listOf("so", "it", "and")) {
            r.lowerWords++
            val c = provider.suggest(req(lw.take(3), listOf(p))).filter { it.kind != CandidateKind.TYPED }.map { it.text }
            if (lw in c) r.lowerWordsRight++
            if (DEBUG) println("chat $p ${lw.take(3)}: $c")
        }
        if (DEBUG) for (n in NAMES.sorted()) println("name ${n.take(2)}: " + provider.suggest(req(n.take(2), listOf("with"))).map { it.text })
        return r
    }
}
