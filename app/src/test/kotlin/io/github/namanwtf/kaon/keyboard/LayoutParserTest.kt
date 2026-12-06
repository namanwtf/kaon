package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutParserTest {
    private fun parse(body: String, header: String = "name: T\nlocale: en-US\n") =
        LayoutParser.parse("t", "$header---\n$body")

    @Test
    fun parsesHeaderAndRows() {
        val l = LayoutParser.parse("id1", "# comment\nname: Test\nlocale: en-US\nscript: latin\n---\na b c\nd e\n")
        assertEquals("id1", l.id)
        assertEquals("Test", l.name)
        assertEquals("en-US", l.locale)
        assertEquals("latin", l.script)
        assertEquals(LayerKind.LETTERS, l.kind)
        assertEquals(2, l.rows.size)
        assertEquals(5, l.keys.size)
        assertEquals(listOf("a", "b", "c", "d", "e"), l.letters)
    }

    @Test
    fun lettersAreLetterKeysAndPunctuationIsText() {
        val l = parse("a ' , 1")
        assertEquals(listOf(KeyType.LETTER, KeyType.TEXT, KeyType.TEXT, KeyType.TEXT), l.keys.map { it.type })
    }

    @Test
    fun upperCaseFormIsDerivedFromTheLocale() {
        val l = parse("a ß", "name: T\nlocale: tr-TR\n")
        assertEquals("A", l.keys[0].shiftedText)
        assertEquals("ß", l.keys[1].shiftedText) // upper case would be two characters
        val tr = parse("i ı", "name: T\nlocale: tr-TR\n")
        assertEquals("İ", tr.keys[0].shiftedText)
        assertEquals("I", tr.keys[1].shiftedText)
        val en = parse("i")
        assertEquals("I", en.keys[0].shiftedText)
    }

    @Test
    fun weightsDefaultToOneAndCanBeSet() {
        val l = parse("a*2.5 b {space} {shift}")
        assertEquals(2.5f, l.keys[0].weight)
        assertEquals(1f, l.keys[1].weight)
        assertEquals(4f, l.keys[2].weight)
        assertEquals(1.5f, l.keys[3].weight)
        assertEquals(9f, l.rows[0].totalWeight)
    }

    @Test
    fun popupsAreOneCharacterEachWithBracedMultiCharacterStrings() {
        val l = parse("a[àá{ab}]")
        assertEquals(listOf("à", "á", "ab"), l.keys[0].popups)
        assertEquals(listOf("À", "Á", "AB"), l.keys[0].shiftedPopups)
    }

    @Test
    fun aDigitAsFirstPopupBecomesTheHint() {
        val l = parse("q[1] w[é1] 5[x]")
        assertEquals("1", l.keys[0].hint)
        assertNull(l.keys[1].hint)
        assertNull(l.keys[2].hint)
    }

    @Test
    fun theDigitGoesLastInThePopupWhenTheKeyHasAccentsSoAPlainLongPressTypesTheAccent() {
        val l = parse("e[3éèê] q[1] a[àá]")
        val e = l.keys[0]
        assertEquals("3", e.hint, "still shown as the corner hint")
        assertEquals(listOf("é", "è", "ê", "3"), e.popups, "the first entry is what a long press types: an accent")
        assertEquals(listOf("É", "È", "Ê", "3"), e.shiftedPopups)
        assertEquals(listOf("1"), l.keys[1].popups, "a key with only its digit keeps it")
        assertEquals(listOf("à", "á"), l.keys[2].popups)
    }

    @Test
    fun noShippedLanguageOffersADigitAsTheFirstPopupOfAKeyThatAlsoHasLetters() {
        for (id in io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport.repo.languageIds) {
            val l = io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport.repo.get(id)
            for (k in l.keys) {
                if (k.popups.size > 1 && k.hint != null) {
                    assertTrue(k.popups.first() != k.hint, "$id: ${k.text} would type its digit on a plain long press")
                    assertEquals(k.hint, k.popups.last(), "$id: ${k.text}")
                }
            }
        }
    }

    @Test
    fun specialKeysAreRecognised() {
        val l = parse("{shift} {delete} {enter} {space} {lang} {comma} {period} {layer:symbols} {layer:symbols2} {layer:letters}")
        assertEquals(
            listOf(
                KeyType.SHIFT, KeyType.DELETE, KeyType.ENTER, KeyType.SPACE, KeyType.LANGUAGE_SWITCH, KeyType.COMMA,
                KeyType.PERIOD, KeyType.LAYER_SWITCH, KeyType.LAYER_SWITCH, KeyType.LAYER_SWITCH,
            ),
            l.keys.map { it.type },
        )
        assertEquals(LayerKind.SYMBOLS1, l.keys[7].target)
        assertEquals(LayerKind.SYMBOLS2, l.keys[8].target)
        assertEquals(LayerKind.LETTERS, l.keys[9].target)
        assertEquals("?123", l.keys[7].label)
        assertEquals("ABC", l.keys[9].label)
    }

    @Test
    fun commaAndPeriodCanTypeOtherCharacters() {
        val l = parse("{comma:،} {period}[؟]")
        assertEquals("،", l.keys[0].text)
        assertEquals(".", l.keys[1].text)
        assertEquals(listOf("؟"), l.keys[1].popups)
    }

    @Test
    fun textKeysTypeAWholeString() {
        val l = parse("{text:.com}")
        assertEquals(KeyType.TEXT, l.keys[0].type)
        assertEquals(".com", l.keys[0].text)
        assertFalse(l.keys[0].hasCase)
    }

    @Test
    fun gapsTakeSpaceButAreNotKeys() {
        val l = parse("{gap:0.5} a b {gap:0.5}")
        assertEquals(2, l.keys.size)
        assertEquals(3f, l.rows[0].totalWeight)
    }

    @Test
    fun backslashMakesSpecialCharactersIntoKeys() {
        val l = parse("\\{ \\[ \\] \\* \\^ \\\\ \\#")
        assertEquals(listOf("{", "[", "]", "*", "^", "\\", "#"), l.keys.map { it.text })
    }

    @Test
    fun explicitShiftedCharacterOverridesTheUpperCaseRule() {
        val l = parse("क^ख[ग]", "name: T\nlocale: hi-IN\n")
        assertEquals("क", l.keys[0].text)
        assertEquals("ख", l.keys[0].shiftedText)
        assertTrue(l.keys[0].hasCase)
        assertEquals(listOf("ग"), l.keys[0].shiftedPopups)
    }

    @Test
    fun combiningMarksAreLettersDrawnOnADottedCircle() {
        val l = parse("ा", "name: T\nlocale: hi-IN\n")
        assertEquals(KeyType.LETTER, l.keys[0].type)
        assertEquals("ा", l.keys[0].text)
        assertEquals("◌ा", l.keys[0].label)
    }

    @Test
    fun lettersHeaderMustMatchTheKeys() {
        LayoutParser.parse("t", "name: T\nlocale: en\nletters: ab\n---\na b\n")
        val e = assertFailsWith<LayoutParseException> {
            LayoutParser.parse("t", "name: T\nlocale: en\nletters: ba\n---\na b\n")
        }
        assertTrue(e.message!!.contains("letters"))
    }

    @Test
    fun errorsNameTheLine() {
        val e = assertFailsWith<LayoutParseException> { parse("a b\nc {nope}") }
        assertEquals(5, e.line) // two header lines, the separator, then the second row
        assertTrue(e.message!!.contains("nope"))
    }

    @Test
    fun rejectsBrokenInput() {
        assertFailsWith<LayoutParseException> { LayoutParser.parse("t", "name: T\nlocale: en\na b") } // no ---
        assertFailsWith<LayoutParseException> { LayoutParser.parse("t", "locale: en\n---\na") } // no name
        assertFailsWith<LayoutParseException> { LayoutParser.parse("t", "name: T\n---\na") } // letters need a locale
        assertFailsWith<LayoutParseException> { parse("") } // no rows
        assertFailsWith<LayoutParseException> { parse("a[b") } // unclosed popup
        assertFailsWith<LayoutParseException> { parse("{shift") } // unclosed brace
        assertFailsWith<LayoutParseException> { parse("a*x") } // bad weight
        assertFailsWith<LayoutParseException> { parse("a*0") } // zero weight
        assertFailsWith<LayoutParseException> { parse("{layer:nowhere}") }
        assertFailsWith<LayoutParseException> { parse("[") } // unescaped special
        assertFailsWith<LayoutParseException> { parse("{gap:1}") } // row without keys
        assertFailsWith<LayoutParseException> { parse("a", "name: T\nlocale: en\nbogus: 1\n") }
        assertFailsWith<LayoutParseException> { parse("a", "name: T\nlocale: en\ndigits: 123\n") }
        assertFailsWith<LayoutParseException> { parse("a", "name: T\nlocale: en\nkind: huge\n") }
    }

    @Test
    fun sharedPagesNeedNoLocale() {
        val l = LayoutParser.parse("symbols1", "name: S\nkind: symbols1\n---\n1 2 3\n")
        assertEquals(LayerKind.SYMBOLS1, l.kind)
        assertFalse(l.isLetterPage)
        assertEquals("", l.locale)
    }

    @Test
    fun rowStartIndexesKeysAcrossRows() {
        val l = parse("a b\n{gap:1} c d e\nf")
        assertEquals(listOf(0, 2, 5), l.rowStart.toList())
        assertNotEquals(0, l.keys.size)
    }

    @Test
    fun rightToLeftIsRecordedAndShiftKeyDetected() {
        val l = parse("a {shift}", "name: T\nlocale: he\ndir: rtl\n")
        assertTrue(l.rtl)
        assertTrue(l.hasShiftKey)
    }
}
