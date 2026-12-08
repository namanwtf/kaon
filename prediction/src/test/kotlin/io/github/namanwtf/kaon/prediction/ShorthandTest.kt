package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShorthandTest {
    private val text = """
        # a comment
        [en]
        gng = going
        ur = your | you're   # two full forms
        lol = -
        bad key! = nothing
        12 = twelve
        = empty
        orphan
        [hi-latn < en]
        nhi = nahi
        ur = tera
        [fr]
        cest = c'est
    """.trimIndent()

    private val s = Shorthand.parse(text)

    @Test
    fun keysFullFormsAndKeptWords() {
        assertEquals(listOf("going"), s.fullForms("en", "gng"))
        assertEquals(listOf("going"), s.fullForms("en", "GNG"), "any case")
        assertEquals(listOf("your", "you're"), s.fullForms("en", "ur"))
        assertEquals(emptyList(), s.fullForms("en", "lol"), "kept as typed, nothing offered")
        assertNull(s.fullForms("en", "going"))
        assertNull(s.fullForms("de", "gng"), "no section, no shorthand")
        assertEquals(listOf("c'est"), s.fullForms("fr", "cest"))
    }

    @Test
    fun aSectionTakesItsParentsEntriesAndItsOwnWin() {
        assertEquals(listOf("nahi"), s.fullForms("hi-latn", "nhi"))
        assertEquals(listOf("going"), s.fullForms("hi-latn", "gng"))
        assertEquals(listOf("tera"), s.fullForms("hi-latn", "ur"))
        assertNull(s.fullForms("en", "nhi"))
    }

    @Test
    fun badLinesAreSkippedAndNothingThrows() {
        assertEquals(setOf("gng", "ur", "lol"), s.entries("en").keys)
        Shorthand.parse("[\n]\n[a < a]\nx = y\n\u0000\n[b < c]\n[c < b]\nz = w")
        assertEquals(emptyMap(), Shorthand.NONE.entries("en"))
    }
}
