package io.github.namanwtf.kaon.spell

import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The spell checker of anyone who has not switched on a language added after 0.1.30 decides exactly as 0.1.30 did.
 * `spell/plan_0.1.30.tsv.gz` was recorded with the code of 0.1.30: for every system language (those of 0.1.30, the new ones,
 * Nepali, Odia and a few with no dictionary, with and without a region or script), a word of every alphabet and a set of
 * switched-on layouts of 0.1.30, the dictionary that checks the word and those that make it known ("-": not checked).
 */
class SpellPlanCompatibilityTest {
    private fun check(locale: String?, word: String, layouts: List<String>): String {
        val enabled = SpellLanguages.enabledLanguages(layouts) { true }
        val session = SpellLanguages.sessionOf(locale, enabled)
        val script = SpellLanguages.scriptOfWord(word) ?: return "-"
        val plan = SpellLanguages.plan(session, script, enabled) ?: return "-"
        return plan.main + ":" + plan.others.joinToString(",")
    }

    @Test
    fun withTheLayoutsOf0130EveryAnswerIsTheOneOf0130() {
        val lines = GZIPInputStream(javaClass.getResourceAsStream("/spell/plan_0.1.30.tsv.gz")!!).bufferedReader().readLines()
        assertTrue(lines.size > 50_000, "${lines.size} cases")
        val wrong = ArrayList<String>()
        for (line in lines) {
            val (locale, word, layouts, expected) = line.split('\t')
            val got = check(locale.takeIf { it != "<null>" }, word, layouts.split(',').filter { it.isNotEmpty() })
            if (got != expected && wrong.size < 20) wrong += "$line -> $got"
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun aPhoneInMarathiOrNepaliChecksDevanagariInHindiAsIn0130() {
        for (session in listOf("mr", "ne")) {
            assertEquals(SpellLanguages.Plan("hi", emptyList()), SpellLanguages.plan(session, "deva", listOf("en", "hi")), session)
            // its Latin words are not checked: the session language is not switched on
            assertNull(SpellLanguages.plan(session, "latn", listOf("en", "hi")), session)
        }
        assertEquals("hi", SpellLanguages.plan(SpellLanguages.ofLocale("ne_NP"), "deva", listOf("en", "hi"))?.main)
    }

    @Test
    fun aPhoneInANewLanguageThatIsNotSwitchedOnLeavesLatinWordsUnchecked() {
        for (session in listOf("bn", "ta", "te", "gu", "kn", "ml", "pa", "ka", "hy", "vi", "sh", "az")) {
            assertNull(SpellLanguages.plan(session, "latn", listOf("en")), session)
        }
        // and its own script has no dictionary switched on
        assertNull(SpellLanguages.plan("bn", "beng", listOf("en")))
    }

    @Test
    fun aSessionInANewLanguageThatIsSwitchedOnChecksItsScriptInItAndLatinInEnglish() {
        assertEquals(SpellLanguages.Plan("bn", emptyList()), SpellLanguages.plan("bn", "beng", listOf("en", "bn")))
        assertEquals(SpellLanguages.Plan("en", emptyList()), SpellLanguages.plan("bn", "latn", listOf("en", "bn")))
        assertEquals(SpellLanguages.Plan("mr", listOf("hi")), SpellLanguages.plan("mr", "deva", listOf("en", "hi", "mr")))
        assertEquals(SpellLanguages.Plan("en", emptyList()), SpellLanguages.plan("mr", "latn", listOf("en", "hi", "mr")))
        assertEquals(SpellLanguages.Plan("ka", emptyList()), SpellLanguages.plan("ka", "geor", listOf("ka", "en")))
        assertEquals(SpellLanguages.Plan("sh", emptyList()), SpellLanguages.plan(SpellLanguages.ofLocale("hr_HR"), "latn", listOf("sh", "sr")))
        assertEquals(SpellLanguages.Plan("sr", emptyList()), SpellLanguages.plan(SpellLanguages.ofLocale("hr_HR"), "cyrl", listOf("sh", "sr")))
    }

    @Test
    fun aSerbianOrCroatianPhoneIsTheSessionOf0130UntilSerboCroatianIsSwitchedOn() {
        val en = listOf("en")
        // 0.1.30: Serbian (also sr_ZZ) was a Cyrillic language, Serbian in Latin letters "sr-latn", Croatian "hr"
        assertEquals("sr", SpellLanguages.sessionOf("sr_ZZ", en))
        assertEquals("sr-latn", SpellLanguages.sessionOf("sr-Latn", en))
        assertEquals("sr-latn", SpellLanguages.sessionOf("sr_Latn_RS", en))
        assertEquals("hr", SpellLanguages.sessionOf("hr_HR", en))
        assertEquals("bs", SpellLanguages.sessionOf("bs", en))
        assertEquals("en", SpellLanguages.plan(SpellLanguages.sessionOf("sr_ZZ", en), "latn", en)?.main)
        assertNull(SpellLanguages.plan(SpellLanguages.sessionOf("hr_HR", en), "latn", en))
        // switched on: the Serbo-Croatian dictionary
        val sh = listOf("en", "sh")
        for (locale in listOf("sr_ZZ", "sr-Latn", "hr_HR", "bs")) {
            assertEquals("sh", SpellLanguages.sessionOf(locale, sh), locale)
            assertEquals(SpellLanguages.Plan("sh", listOf("en")), SpellLanguages.plan(SpellLanguages.sessionOf(locale, sh), "latn", sh), locale)
        }
        // every other locale is the same either way
        for (locale in listOf("en_US", "hi_ZZ", "hi_IN", "mr_IN", "bn", "ka_GE", "sr_RS", "iw_IL"))
            assertEquals(SpellLanguages.ofLocale(locale), SpellLanguages.legacyOfLocale(locale), locale)
    }
}
