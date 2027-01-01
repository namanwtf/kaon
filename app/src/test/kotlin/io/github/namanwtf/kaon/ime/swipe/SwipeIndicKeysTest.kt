package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.swipe.SwipeEngine
import io.github.namanwtf.kaon.swipe.SwipeLayout
import io.github.namanwtf.kaon.swipe.SwipeLexiconBuilder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Swipe through every key (Indian scripts)" (`swipe_indic_keys`, after 0.1.39): on the nine InScript layouts a swipe passes
 * the vowel signs, the virama and the anusvara too, and a letter on a key's shift or long press folds onto that key. Off, every
 * layout's swipe keys are exactly those of 0.1.39; on, only the InScript layouts change.
 */
class SwipeIndicKeysTest {
    private val inscript = listOf("hi", "bn", "mr", "ta", "te", "gu", "kn", "ml", "pa").map { "${it}_inscript" }

    private fun same(a: SwipeLayout?, b: SwipeLayout?, id: String) {
        if (a == null || b == null) {
            assertEquals(a == null, b == null, id)
            return
        }
        assertContentEquals(a.letters, b.letters, id)
        assertContentEquals(a.centersX, b.centersX, id)
        assertContentEquals(a.centersY, b.centersY, id)
        assertEquals(a.keyWidth, b.keyWidth, id)
        assertEquals(a.folds, b.folds, id)
    }

    /** The swipe keys of 0.1.39: a key whose text is one letter ([SwipeLayouts.fromGeometry] as it was). */
    private fun layout0139(id: String): SwipeLayout? {
        val (geo, _) = SwipeTestSupport.geometry(id)
        val keep = geo.letters.indices.filter { geo.letters[it].length == 1 && geo.letters[it][0].isLetter() && geo.right[it] > geo.left[it] }
        if (keep.size < SwipeLayouts.MIN_LETTERS) return null
        return SwipeLayout.fromKeyRects(
            CharArray(keep.size) { geo.letters[keep[it]][0].lowercaseChar() },
            FloatArray(keep.size) { geo.left[keep[it]] }, FloatArray(keep.size) { geo.top[keep[it]] },
            FloatArray(keep.size) { geo.right[keep[it]] }, FloatArray(keep.size) { geo.bottom[keep[it]] },
        )
    }

    @Test
    fun offEveryLayoutHasTheSwipeKeysOf0139() {
        for (id in SwipeTestSupport.repo.languageIds) {
            val (geo, _) = runCatching { SwipeTestSupport.geometry(id) }.getOrNull() ?: continue
            val off = SwipeLayouts.fromGeometry(geo, everyKey = false)
            same(layout0139(id), off, id)
            assertTrue(off == null || off.folds.isEmpty(), id)
            // the default of the function is off
            same(off, SwipeLayouts.fromGeometry(geo), id)
        }
    }

    @Test
    fun onOnlyTheInscriptLayoutsChange() {
        var others = 0
        for (id in SwipeTestSupport.repo.languageIds) {
            if (id in inscript) continue
            val (geo, _) = runCatching { SwipeTestSupport.geometry(id) }.getOrNull() ?: continue
            same(SwipeLayouts.fromGeometry(geo, everyKey = false), SwipeLayouts.fromGeometry(geo, everyKey = true), id)
            others++
        }
        assertTrue(others > 50, "$others layouts checked")
    }

    @Test
    fun onAnInscriptLayoutEveryDictionaryWordCanBeSwiped() {
        for (id in inscript) {
            val (geo, _) = SwipeTestSupport.geometry(id)
            val off = assertNotNull(SwipeLayouts.fromGeometry(geo, everyKey = false), id)
            val on = assertNotNull(SwipeLayouts.fromGeometry(geo, everyKey = true), id)
            // the vowel signs and the virama are keys now, the consonants keep their places
            assertTrue(on.size > off.size + 8, "$id: ${off.size} -> ${on.size} keys")
            for (c in off.letters) assertTrue(c in on.letters, "$id: $c")
            assertTrue(on.folds.isNotEmpty(), id)
            val lang = id.substringBefore('_')
            val dict = KdicDictionary.read(File("src/main/assets/dicts/$lang.kdic").readBytes())
            val words = KdicSwipeWordSource.words(dict)
            val lexOff = SwipeLexiconBuilder.build(off.letters, words)
            val lexOn = SwipeLexiconBuilder.build(on.letters, words, on.folds)
            assertTrue(lexOn.wordCount >= words.size * 0.99, "$id: ${lexOn.wordCount} of ${words.size} words have a path")
            assertTrue(lexOff.wordCount < words.size * 0.7, "$id: 0.1.39 swiped ${lexOff.wordCount} of ${words.size}")
        }
    }

    @Test
    fun aStrokeThroughTheKeysOfAHindiWordWithAVowelSignAndAShiftedLetterIsReadAsIt() {
        val (geo, _) = SwipeTestSupport.geometry("hi_inscript")
        val on = SwipeLayouts.fromGeometry(geo, everyKey = true)!!
        val dict = KdicDictionary.read(File("src/main/assets/dicts/hi.kdic").readBytes())
        val lex = SwipeLexiconBuilder.build(on.letters, KdicSwipeWordSource.words(dict), on.folds)
        val engine = SwipeEngine.geometricOnly() // the app's unit tests decode without the encoder
        try {
            for ((word, keys) in listOf("किताब" to "किताब", "भारत" to "बारत", "आपका" to "ापका")) {
                val t = SwipeTestSupport.trace(geo, keys)
                val got = engine.decode(FloatArray(t.size) { t[it].first }, FloatArray(t.size) { t[it].second }, LongArray(t.size) { t[it].third }, t.size, on, lex, 3)
                assertTrue(got.take(3).any { it.surface == word }, "$word: ${got.map { it.surface }}")
            }
        } finally {
            engine.close()
        }
    }
}
