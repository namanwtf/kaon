package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.prediction.WordFlags
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeBufferTest {
    @Test
    fun collectsPointsInOrder() {
        val b = StrokeBuffer(16)
        b.add(1f, 2f, 10)
        b.add(3f, 4f, 20)
        b.addFinal(5f, 6f, 30)
        val s = b.snapshot()
        assertEquals(3, s.size)
        assertContentEquals(floatArrayOf(1f, 3f, 5f), s.xs)
        assertContentEquals(floatArrayOf(2f, 4f, 6f), s.ys)
        assertContentEquals(longArrayOf(10, 20, 30), s.ts)
    }

    @Test
    fun ignoresNonFinitePoints() {
        val b = StrokeBuffer(16)
        b.add(Float.NaN, 1f, 0)
        b.add(1f, Float.POSITIVE_INFINITY, 1)
        b.addFinal(Float.NaN, 0f, 2)
        assertEquals(0, b.size)
    }

    @Test
    fun theFinalPointIsNotDuplicated() {
        val b = StrokeBuffer(16)
        b.add(1f, 1f, 5)
        b.addFinal(1f, 1f, 5)
        assertEquals(1, b.size)
        b.addFinal(1f, 1f, 6) // same place, later: kept (it carries the lift time)
        assertEquals(2, b.size)
    }

    @Test
    fun clearStartsOver() {
        val b = StrokeBuffer(8)
        repeat(20) { b.add(it.toFloat(), 0f, it.toLong()) }
        b.clear()
        assertEquals(0, b.size)
        assertEquals(1, b.sampleStep)
        b.add(7f, 7f, 7)
        assertEquals(1, b.snapshot().size)
    }

    @Test
    fun aVeryLongStrokeIsThinnedInsteadOfCutOff() {
        val b = StrokeBuffer(16)
        for (i in 0 until 1000) b.add(i.toFloat(), 0f, i.toLong())
        b.addFinal(1000f, 0f, 1000)
        val s = b.snapshot()
        assertTrue(s.size <= 16)
        assertTrue(b.sampleStep > 1)
        assertEquals(0f, s.xs[0]) // the start is kept
        assertEquals(1000f, s.xs[s.size - 1]) // and so is the end
        for (i in 1 until s.size) assertTrue(s.xs[i] > s.xs[i - 1], "order is preserved")
        // the kept points cover the whole stroke, not just its beginning
        assertTrue(s.xs[s.size - 2] > 500f)
    }

    @Test
    fun theSnapshotIsACopy() {
        val b = StrokeBuffer(8)
        b.add(1f, 1f, 1)
        val s = b.snapshot()
        b.clear()
        b.add(9f, 9f, 9)
        assertEquals(1f, s.xs[0])
    }

    @Test
    fun tinyCapacityIsRejected() {
        assertFailsWith<IllegalArgumentException> { StrokeBuffer(2) }
    }
}

class SwipeLayoutsTest {
    @Test
    fun theEnglishKeyboardBecomesA26LetterLayout() {
        val (geo, _) = SwipeTestSupport.geometry()
        val layout = assertNotNull(SwipeLayouts.fromGeometry(geo))
        assertEquals(26, layout.size)
        assertEquals("qwertyuiopasdfghjklzxcvbnm".toSet(), layout.letters.toSet())
    }

    @Test
    fun keyCentresAreNormalisedOverTheLetterKeyBoundingBox() {
        val (geo, _) = SwipeTestSupport.geometry()
        val layout = assertNotNull(SwipeLayouts.fromGeometry(geo))
        val l = geo.left.min()
        val t = geo.top.min()
        val r = geo.right.max()
        val b = geo.bottom.max()
        assertEquals(l, layout.originX)
        assertEquals(t, layout.originY)
        assertEquals(r - l, layout.width, 0.01f)
        assertEquals(b - t, layout.height, 0.01f)
        val (qx, qy) = SwipeTestSupport.centre(geo, 'q')
        val col = layout.indexOf('q')
        assertEquals((qx - l) / (r - l), layout.centersX[col], 1e-4f)
        assertEquals((qy - t) / (b - t), layout.centersY[col], 1e-4f)
        // q is the top left key, m on the bottom row
        assertTrue(layout.centersX[col] < 0.1f && layout.centersY[col] < 0.2f)
        assertTrue(layout.centersY[layout.indexOf('m')] > 0.8f)
    }

    @Test
    fun theKeyWidthIsTheTypicalKeyWidthInPixels() {
        val (geo, _) = SwipeTestSupport.geometry()
        val layout = assertNotNull(SwipeLayouts.fromGeometry(geo))
        val q = geo.letters.indexOf("q")
        assertEquals(geo.right[q] - geo.left[q], layout.keyWidth, 1f)
    }

    @Test
    fun otherLanguageLayoutsConvertWhenTheirKeysAreSingleLetters() {
        for (id in listOf("en_dvorak", "de_qwertz", "fr_azerty", "es_qwerty", "ru_jcuken", "el_greek")) {
            val (geo, _) = SwipeTestSupport.geometry(id)
            val layout = assertNotNull(SwipeLayouts.fromGeometry(geo), id)
            assertTrue(layout.size >= 24, "$id has ${layout.size} letters")
        }
    }

    @Test
    fun symbolPagesAndPadsHaveNoLayout() {
        val (geo, _) = SwipeTestSupport.geometry(layer = LayerKind.SYMBOLS1)
        assertNull(SwipeLayouts.fromGeometry(geo))
        val empty = LetterKeyGeometry(emptyList(), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), 100f, 100f, "x")
        assertNull(SwipeLayouts.fromGeometry(empty))
    }

    @Test
    fun clusterKeysAndEmptyRectanglesAreSkipped() {
        val (geo, _) = SwipeTestSupport.geometry()
        val letters = geo.letters.toMutableList()
        letters[0] = "qu" // a two letter key is not a letter key
        val right = geo.right.copyOf()
        right[1] = geo.left[1] // an empty rectangle
        val g = LetterKeyGeometry(letters, geo.left, geo.top, right, geo.bottom, geo.viewWidth, geo.viewHeight, geo.layoutId)
        val layout = assertNotNull(SwipeLayouts.fromGeometry(g))
        assertEquals(24, layout.size)
        assertEquals(-1, layout.indexOf('w'))
    }

    @Test
    fun tooFewUsableKeysGiveNoLayout() {
        val (geo, _) = SwipeTestSupport.geometry()
        val g = LetterKeyGeometry(
            geo.letters.take(9), geo.left, geo.top, geo.right, geo.bottom, geo.viewWidth, geo.viewHeight, geo.layoutId,
        )
        assertNull(SwipeLayouts.fromGeometry(g))
    }

    @Test
    fun mismatchedArraysAreRejectedNotCrashed() {
        val (geo, _) = SwipeTestSupport.geometry()
        val g = LetterKeyGeometry(geo.letters, geo.left.copyOf(5), geo.top, geo.right, geo.bottom, 1f, 1f, "x")
        assertNull(SwipeLayouts.fromGeometry(g))
    }

    @Test
    fun duplicateLettersKeepTheFirstKey() {
        val (geo, _) = SwipeTestSupport.geometry()
        val letters = geo.letters.toMutableList()
        letters[5] = letters[0] // a second q
        val layout = assertNotNull(SwipeLayouts.fromGeometry(LetterKeyGeometry(letters, geo.left, geo.top, geo.right, geo.bottom, 1f, 1f, "x")))
        assertEquals(25, layout.size)
    }
}

class SwipeWordSourceTest {
    private val en = SwipeTestSupport.englishDictionary

    @Test
    fun theEnglishDictionaryGivesAFullLexicon() {
        val words = KdicSwipeWordSource.words(en)
        assertTrue(words.size > 55_000, "got ${words.size}")
        assertTrue(words.all { (w, f) -> w.isNotEmpty() && f in 1..255 })
        assertTrue(words.zipWithNext().all { (a, b) -> a.second >= b.second }, "most frequent first")
        assertEquals("the", words.first().first.lowercase())
    }

    @Test
    fun offensiveWordsAreLeftOutAndNamesKeepTheirCapitals() {
        val surfaces = KdicSwipeWordSource.words(en).map { it.first }.toSet()
        assertTrue("Paris" in surfaces)
        assertTrue("I'm" in surfaces)
        assertTrue(en.words().none { en.flags(it) and WordFlags.OFFENSIVE != 0 && en.displayForm(it) in surfaces })
    }

    @Test
    fun everyLayoutLanguageHasADictionaryAndSwipeWords() {
        val dicts = SwipeTestSupport.dictionaries
        val source = KdicSwipeWordSource(dicts)
        // the dictionaries of fewer than 20 000 words: Vietnamese (10 000 syllables) and the Common Voice ones of Swahili,
        // Basque and Welsh (docs/MULTILANGUAGE.md, "More languages")
        val small = setOf("vi_qwerty", "sw_qwerty", "eu_qwerty", "cy_qwerty")
        for (id in SwipeTestSupport.repo.languageIds) {
            // Japanese and Chinese convert what is typed and are not swiped (docs/CJK.md): no word list of theirs
            if (io.github.namanwtf.kaon.ime.cjk.Cjk.converts(id)) {
                assertFalse(source.isAvailable(id), id)
                continue
            }
            assertTrue(source.isAvailable(id), id)
            val size = source.load(id).size
            assertTrue(size > (if (id in small) 9_000 else 20_000), "$id: $size")
        }
        assertFalse(source.isAvailable("xx_qwerty"))
        assertTrue(source.load("xx_qwerty").isEmpty())
    }
}

class SwipeResultsTest {
    private fun c(s: String, score: Double = 0.0) = SwipeCandidate(s, score, 100)

    @Test
    fun keepsTheBestFirstAndCapsTheCount() {
        assertEquals(listOf("the", "tie", "toe"), SwipeResults.format(listOf(c("the"), c("tie"), c("toe"), c("tee")), false))
        assertEquals(listOf("the", "tie"), SwipeResults.format(listOf(c("the"), c("tie"), c("toe")), false, max = 2))
    }

    @Test
    fun shiftCapitalisesTheFirstLetter() {
        assertEquals(listOf("The", "Tie"), SwipeResults.format(listOf(c("the"), c("tie")), true))
    }

    @Test
    fun capsLockWritesTheWholeWordInCapitals() {
        assertEquals(listOf("HELLO", "HELLS"), SwipeResults.format(listOf(c("hello"), c("hells")), true, allCaps = true))
        assertEquals(listOf("DON'T"), SwipeResults.format(listOf(c("don't")), true, allCaps = true))
        // in Turkish the dotted i keeps its dot in capitals
        assertEquals(listOf("İYİ"), SwipeResults.format(listOf(c("iyi")), true, locale = java.util.Locale.forLanguageTag("tr"), allCaps = true))
    }

    @Test
    fun duplicatesAndEmptyWordsAreDropped() {
        assertEquals(listOf("a", "b"), SwipeResults.format(listOf(c("a"), c(""), c("a"), c("b")), false))
        assertEquals(emptyList(), SwipeResults.format(emptyList(), true))
    }
}
