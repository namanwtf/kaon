package io.github.namanwtf.kaon.keyboard.emoji

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What may suggest an emoji while typing. The word list of the app is the hand-written curated list plus the words that are the
 * whole name of an emoji; common words, flags and country words, religion, health, drink, violence and so on are never derived,
 * and the deny list refuses them even when a curated line or an emoji name has them.
 */
class EmojiSuggestionQualityTest {
    private val list = EmojiTestSupport.realList()
    private val index = EmojiTestSupport.realIndex(list)
    private val curated = words("../tools/emoji/curated_suggest_en.txt", firstOnly = true)
    private val deny = words("../tools/emoji/deny_suggest_en.txt", firstOnly = false)
    private val top = File("../swipe/src/test/resources/swipe/en_wordfreq_50k.tsv").readLines()
        .filter { !it.startsWith("#") && it.isNotBlank() }.map { it.substringBefore('\t').lowercase() }

    private fun words(path: String, firstOnly: Boolean): Set<String> {
        val out = HashSet<String>()
        for (raw in File(path).readLines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("# ") || line == "#") continue
            val parts = line.split(Regex("\\s+"))
            if (firstOnly) out += parts[0] else out += parts
        }
        return out
    }

    private fun indexWords() = (0 until index.size).map { index.word(it) }

    private fun emojiOf(word: String): EmojiEntry {
        val buf = word.toCharArray()
        return list.entries[index.firstEmoji(index.find(buf, buf.size))]
    }

    @Test
    fun noDerivedSuggestionExistsForAnyOfTheTop2000Words() {
        val derived = indexWords().filter { it !in curated }
        val common = top.take(2000).toSet()
        val bad = derived.filter { it in common }
        assertTrue(bad.isEmpty(), "derived suggestions for very common words: $bad")
    }

    @Test
    fun everyDerivedWordIsTheWholeNameOfItsEmojiAndNeverAPersonSymbolOrFlag() {
        for (w in indexWords().filter { it !in curated }) {
            val e = emojiOf(w)
            assertTrue(e.category !in setOf(EmojiCategory.PEOPLE, EmojiCategory.SYMBOLS, EmojiCategory.FLAGS), "$w -> ${e.name}")
            assertEquals(w, e.name.lowercase().replace("ñ", "n"), "$w is not the whole name of ${e.text}")
        }
    }

    @Test
    fun noDeniedWordSuggestsAnythingEvenWhenItIsAnExactName() {
        assertTrue(deny.size > 250, "the deny list: ${deny.size} words")
        val words = indexWords().toSet()
        assertEquals(emptyList(), deny.filter { it in words }.sorted())
        // the plural rule must not find them either
        for (d in deny) {
            val buf = (d + "s").toCharArray()
            if (buf.size >= 4 && d in words) error("plural of $d")
        }
    }

    @Test
    fun theDenyListNamesTheSensitiveAreas() {
        val must = listOf(
            "muslim", "christian", "jewish", "hindu", "god", "pray", "mosque", "synagogue", // religion
            "gay", "lesbian", "queer", "trans", "pride", "rainbow", // orientation
            "cancer", "sick", "depression", "covid", // health
            "die", "dead", "blood", "skull", "bomb", "gun", "knife", "suicide", // death and violence
            "drug", "drugs", "weed", "beer", "wine", "drunk", "cigarette", // drugs and drink
            "india", "pakistan", "china", "israel", "flag", "turkey", // nationality and flags
            "fat", "ugly", "stupid", // insults
        )
        assertEquals(emptyList(), must.filter { it !in deny })
        println("DENY-LIST words (${deny.size}): " + deny.sorted().joinToString(" "))
    }

    @Test
    fun theCuratedListHasNoDeniedWordAndNoOkHand() {
        assertEquals(emptyList(), curated.filter { it in deny }.sorted())
        val text = File("../tools/emoji/curated_suggest_en.txt").readLines().filter { !it.startsWith("#") }.joinToString("\n")
        assertTrue("👌" !in text, "the OK hand")
    }

    @Test
    fun theCommonWordsThatTheTrapsNamedAreNotSuggested() {
        val words = indexWords().toSet()
        for (w in listOf("family", "order", "class", "check", "cancer", "die", "trans", "queer", "lesbian", "pride", "muslim",
            "christian", "jewish", "hindu", "blood", "drugs", "drunk", "skeleton", "ever", "there", "still", "place", "found", "company")) {
            assertTrue(w !in words, "$w suggests an emoji")
        }
        val flags = indexWords().filter { emojiOf(it).category == EmojiCategory.FLAGS }
        assertEquals(emptyList(), flags, "no flag is suggested")
    }

    @Test
    fun noPrefixOfACommonWordShowsAnEmoji() {
        // the typing states "ever", "ther", "stil", "plac", "foun", "compa" and every other prefix of the 6,000 most common words
        val suggester = EmojiSuggester(index)
        val bad = ArrayList<String>()
        val endings = listOf("", "s", "es", "d", "ed", "ing", "er", "ers", "y", "ies")
        val own = indexWords()
        for (w in top.take(6000)) {
            if (w.length < 3 || !w.all { it in 'a'..'z' }) continue
            // a word that is itself suggested, or is one with an ending, may show its own emoji a little early
            if (own.any { x -> w.startsWith(x) && w.substring(x.length) in endings }) continue
            for (n in 1 until w.length) {
                suggester.reset()
                val before = w.substring(0, n)
                if (suggester.update("the", true, true) >= 0 && suggester.update(before, false, false) > 0 && isPrefixOnly(before)) {
                    bad += "$w@$n"
                    break
                }
            }
        }
        assertEquals(emptyList(), bad.take(20), "prefix states of common words that show an emoji")
    }

    /** The typed state is a real prefix of a longer common word, not itself a word with a suggestion. */
    private fun isPrefixOnly(typed: String): Boolean {
        val buf = typed.toCharArray()
        val plural = if (typed.endsWith("s")) typed.dropLast(1).toCharArray() else null
        return index.find(buf, buf.size) < 0 && (plural == null || index.find(plural, plural.size) < 0)
    }

    @Test
    fun theSuggestionShareOfCommonWordsIsSmall() {
        val exact = { w: String ->
            val b = w.toCharArray()
            index.find(b, b.size) >= 0 || (w.length >= 4 && w.endsWith("s") && w.dropLast(1).toCharArray().let { index.find(it, it.size) >= 0 })
        }
        val share6000 = top.take(6000).count(exact)
        val share2000 = top.take(2000).count(exact)
        println("SUGGEST-QUALITY words=${index.size} curated=${curated.size} derived=${indexWords().count { it !in curated }} " +
            "top2000-trigger=$share2000 top6000-trigger=$share6000 (${share6000 * 100.0 / 6000}%)")
        assertTrue(share2000 <= 150, "top 2000 words that trigger a chip: $share2000")
        assertTrue(share6000 <= 320, "top 6000 words that trigger a chip: $share6000")
    }
}
