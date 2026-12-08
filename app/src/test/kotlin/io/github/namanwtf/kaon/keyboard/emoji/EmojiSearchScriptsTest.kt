package io.github.namanwtf.kaon.keyboard.emoji

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.Normalizer
import java.util.Locale
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Emoji search in scripts whose vowel signs are marks (Devanagari, Arabic, Hebrew), English words on a keyboard with names
 * in its own language, and English exactly as in 0.1.13.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiSearchScriptsTest {
    private fun data(layout: String, local: Boolean = true): EmojiData {
        val repo = EmojiTestSupport.repository()
        repo.localNames = local
        repo.ensureLoaded(layout)
        return repo.data!!
    }

    private fun top(d: EmojiData, query: String, n: Int) = d.search.search(query).take(n).map { it.text }

    // ---- Hindi: a vowel sign is part of its word ----

    @Test fun dilFindsHeartsAndOnlyHearts() {
        val d = data("hi_inscript")
        val all = d.search.search("दिल", limit = 1000)
        assertContains(top(d, "दिल", 3), "❤️")
        // every result really has the word: "दिल" is not "द" + "ल"
        for (e in all) assertTrue("दिल" in e.name || e.keywords.any { "दिल" in it }, "${e.text} ${e.name}")
        assertTrue(all.size < 50, "${all.size} results")
        assertEquals("❤️", top(d, "लाल दिल", 1).single())
    }

    @Test fun ronaFindsACryingFace() {
        val d = data("hi_inscript")
        val three = top(d, "रोना", 3)
        assertTrue(three.any { it == "😢" || it == "😭" }, "$three")
        assertTrue(d.search.search("रोना", limit = 1000).size < 20)
    }

    @Test fun hansiAndChaandAreNotFragments() {
        val d = data("hi_inscript")
        val laugh = d.search.search("हंसी").map { it.text }
        assertFalse("🦢" in laugh, "हंस (swan) is not हंसी")
        assertContains(laugh, "😂")
        // candrabindu and anusvara are written for each other
        assertEquals(top(d, "चाँद", 10), top(d, "चांद", 10))
        val moon = top(d, "चाँद", 4)
        assertFalse("🔎" in moon, "$moon")
        assertTrue(moon.all { it in "🌑🌒🌓🌔🌕🌖🌗🌘🌙🌚🌛🌜🌝🎑☪️" }, "$moon")
        // and the nukta is optional
        assertEquals("🍕", top(d, "पिज्जा", 1).single())
        assertEquals("🐕", top(d, "कुत्ता", 1).single())
        assertEquals("🔥", top(d, "आग", 1).single())
    }

    // ---- Arabic and Hebrew ----

    @Test fun arabicWithAndWithoutShortVowels() {
        val d = data("ar_standard")
        assertEquals("❤️", top(d, "قلب أحمر", 1).single())
        assertEquals("🐕", top(d, "كلب", 1).single())
        assertEquals("☀️", top(d, "شمس", 1).single())
        // the name is "وجه يبكي بكاءً مرتفعًا": tanwin is optional
        assertContains(top(d, "بكاء", 3), "😭")
        assertEquals(top(d, "بكاءً", 5), top(d, "بكاء", 5))
    }

    @Test fun hebrew() {
        val d = data("he_standard")
        assertEquals("❤️", top(d, "לב אדום", 1).single())
        assertEquals("🐕", top(d, "כלב", 1).single())
        assertEquals("🔥", top(d, "אש", 1).single())
        assertContains(top(d, "בוכה", 3), "😢")
    }

    // ---- English words on a keyboard with names in its own language ----

    @Test fun anEnglishWholeWordBeatsTheStartOfAWord() {
        assertEquals("🐕", top(data("de_qwertz"), "dog", 1).single(), "not the Hotdog")
        assertEquals("☀️", top(data("hi_latn_qwerty"), "sun", 1).single())
        val flags = top(data("hi_inscript"), "flag", 5)
        assertTrue(flags.all { it.codePoints().allMatch { c -> c in 0x1F1E6..0x1F1FF } }, "$flags")
        assertEquals("🍕", top(data("hi_inscript"), "pizza", 1).single())
        assertEquals("😂", top(data("de_qwertz"), "joy", 1).single())
        // and its own words still come first
        assertEquals("🐶", top(data("de_qwertz"), "hundegesicht", 1).single())
        assertEquals("🐕", top(data("de_qwertz"), "hund", 1).single())
    }

    // ---- English as in 0.1.13 ----

    @Test fun englishIsExactlyAsBefore() {
        val queries = LinkedHashSet<String>()
        val d = data("en_qwerty")
        assertEquals("en", d.nameLanguage)
        for (e in d.list.entries) for (w in e.name.split(' ', ':', ',', '-')) if (w.length >= 2) {
            queries += w
            queries += w.take(2)
        }
        queries += listOf("red heart", "thumbs up", "face with", "cafe", "café", "pinata", "piñata", "flag de", "smi fa", "1st")
        val old = Search0113(d.list.entries)
        for (q in queries) assertEquals(old.search(q).map { it.text }, d.search.search(q).map { it.text }, q)
        // the same with the English names on any layout
        val de = data("de_qwertz", local = false)
        val oldDe = Search0113(de.list.entries)
        for (q in listOf("dog", "heart", "flag", "sun", "smile", "freude")) assertEquals(oldDe.search(q).map { it.text }, de.search.search(q).map { it.text }, q)
    }

    /** The search of 0.1.13, word for word. */
    private class Search0113(private val entries: List<EmojiEntry>, private val locale: Locale = Locale.ROOT) {
        private class Words(val name: Array<String>, val keywords: Array<String>)

        private val words: Array<Words> = Array(entries.size) { i ->
            val e = entries[i]
            Words(split(e.name), e.keywords.flatMap { split(it).asList() }.distinct().toTypedArray())
        }

        fun search(query: String, limit: Int = EmojiSearch.MAX_RESULTS): List<EmojiEntry> {
            val tokens = split(query)
            if (tokens.isEmpty()) return emptyList()
            val scored = ArrayList<Pair<Int, EmojiEntry>>()
            for (i in entries.indices) {
                var total = 0
                var ok = true
                for (t in tokens) {
                    val s = score(words[i], t)
                    if (s == 0) {
                        ok = false
                        break
                    }
                    total += s
                }
                if (ok) scored += total to entries[i]
            }
            scored.sortWith(compareBy<Pair<Int, EmojiEntry>> { -it.first }.thenBy { it.second.index })
            return scored.take(limit).map { it.second }
        }

        private fun score(w: Words, token: String): Int {
            var best = 0
            for (k in w.name.indices) {
                val word = w.name[k]
                val s = when {
                    word == token -> if (k == 0) 105 else 100
                    word.startsWith(token) -> if (k == 0) 85 else 80
                    else -> 0
                }
                if (s > best) best = s
            }
            if (best >= 80) return best
            for (word in w.keywords) {
                val s = when {
                    word == token -> 60
                    word.startsWith(token) -> 40
                    else -> 0
                }
                if (s > best) best = s
            }
            return best
        }

        private fun split(s: String): Array<String> = fold(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toTypedArray()

        private fun fold(s: String): String {
            val d = Normalizer.normalize(s.lowercase(locale), Normalizer.Form.NFD)
            val sb = StringBuilder(d.length)
            for (c in d) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sb.append(c)
            return sb.toString()
        }
    }
}
