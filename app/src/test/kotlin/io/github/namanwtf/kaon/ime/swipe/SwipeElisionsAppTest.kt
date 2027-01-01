package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.ime.Elision
import io.github.namanwtf.kaon.swipe.SwipeElisions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** "Elided words in one swipe" in the keyboard: the swipe words, the sentence context, and off being exactly 0.1.39. */
class SwipeElisionsAppTest {

    private val dicts = SwipeTestSupport.dictionaries
    private val base = KdicSwipeWordSource(dicts)

    @Test
    fun theHeadsOfTheSwipeModuleAreTheKeyboards() {
        // kept equal by hand: the swipe module cannot read the app's Elision
        assertEquals(Elision.LANGUAGES, SwipeElisions.ELISION_HEADS.keys)
        for ((language, heads) in SwipeElisions.ELISION_HEADS) {
            for (h in heads) assertEquals("", Elision.split("$h'", language)?.tail, "$language: $h")
            assertEquals(heads, Elision.heads(language), language)
        }
        assertEquals(SwipeElisions.LANGUAGES, Elision.LANGUAGES)
    }

    @Test
    fun onAFrenchLayoutTheGluedFormsAreSwipeWordsAndTheLoneHeadsAreNot() {
        val on = ElidedSwipeWordSource(base) { true }
        val words = on.load("fr_azerty").toMap()
        for (w in listOf("l'homme", "c'est", "qu'il", "j'ai", "d'abord", "n'est", "aujourd'hui")) assertTrue(w in words, w)
        for (w in listOf("qu", "jusqu", "lorsqu", "aujourd")) assertFalse(w in words, w)
        // "c'est" ahead of the chat form "cest", "la" ahead of "l'a"
        assertTrue(words.getValue("c'est") > (words["cest"] ?: 0))
        assertTrue(words.getValue("la") > (words["l'a"] ?: 0))
        val it = on.load("it_qwerty").toMap()
        for (w in listOf("l'anno", "dell'anno", "c'è", "un'altra")) assertTrue(w in it, w)
        assertFalse("dell" in it)
        // the lexicon is another one than without the setting
        assertEquals(2 * base.version("fr_azerty") + 1, on.version("fr_azerty"))
    }

    @Test
    fun offOrOnALayoutWithoutElisionTheWordsAreExactlyThoseOf0139() {
        var enabled = false
        val source = ElidedSwipeWordSource(base) { enabled }
        for (layout in listOf("fr_azerty", "it_qwerty", "en_qwerty", "de_qwertz", "es_qwerty", "pt_qwerty")) {
            assertEquals(base.load(layout), source.load(layout), layout)
            assertEquals(2 * base.version(layout), source.version(layout), layout)
        }
        enabled = true
        for (layout in listOf("en_qwerty", "de_qwertz", "es_qwerty", "pt_qwerty")) {
            assertEquals(base.load(layout), source.load(layout), layout)
            assertEquals(2 * base.version(layout), source.version(layout), layout)
        }
        // a glued form of a lexicon built while on is not offered once the setting is off
        source.load("fr_azerty")
        assertTrue(source.offers("fr_azerty", "l'homme"))
        enabled = false
        assertFalse(source.offers("fr_azerty", "l'homme"))
        assertTrue(source.offers("fr_azerty", "homme"))
    }

    @Test
    fun theContextReadsAGluedWordByTheWordAfterItsApostrophe() {
        val dict = assertNotNull(dicts.get("fr_azerty"))
        val on = SwipeContextSource(dicts, null, elisions = { true })
        val off = SwipeContextSource(dicts, null)
        // "de l'homme": the word after "de" is asked about as "homme", as the pairs count it
        val plain = assertNotNull(off.priorFor("fr_azerty", "de"))
        val glued = assertNotNull(on.priorFor("fr_azerty", "de"))
        assertEquals(plain.bonus("homme", dict.frequency("homme")), glued.bonus("l'homme", dict.frequency("homme")))
        // after "l'homme" the pairs of "homme"
        val after = assertNotNull(on.priorFor("fr_azerty", "l'homme"))
        val ofHomme = assertNotNull(off.priorFor("fr_azerty", "homme"))
        for (w in listOf("qui", "est", "de", "et")) assertEquals(ofHomme.bonus(w, dict.frequency(w)), after.bonus(w, dict.frequency(w)), w)
        // off, or on another layout, exactly the prior of 0.1.39
        val en = assertNotNull(dicts.get("en_qwerty"))
        val enOn = assertNotNull(SwipeContextSource(dicts, null, elisions = { true }).priorFor("en_qwerty", "we"))
        val enOff = assertNotNull(SwipeContextSource(dicts, null).priorFor("en_qwerty", "we"))
        for (w in listOf("are", "were", "we're", "art")) assertEquals(enOff.bonus(w, en.frequency(w)), enOn.bonus(w, en.frequency(w)), w)
    }
}
