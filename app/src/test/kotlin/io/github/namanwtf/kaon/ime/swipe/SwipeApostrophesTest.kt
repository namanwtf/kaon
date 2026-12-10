package io.github.namanwtf.kaon.ime.swipe

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.HabitsKeyboard
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.swipe.SwipeEngine
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Fix missing apostrophes" › "Also for swiped words", through the real swipe path: a stroke through the key centres of a word
 * is decoded by [SwipeTypingController] against the layout's real dictionary ([KdicSwipeWordSource]), its words go to the real
 * [InputLogic] and [io.github.namanwtf.kaon.ime.KdicSuggestionProvider], as on the phone. 0.1.25 committed a swiped "im" on the
 * Hinglish layout as "im" (the owner's "Im here at ..."); now it is "I'm", with "im" next on the strip.
 */
class SwipeApostrophesTest {

    private class Setup(val layout: String, val enabled: List<String>, val mix: Boolean) {
        override fun toString() = "$layout $enabled mix=$mix"
    }

    private val hinglish = Setup("hi_latn_qwerty", listOf("hi_latn_qwerty"), false)
    private val hinglishEnglish = Setup("hi_latn_qwerty", listOf("hi_latn_qwerty", "en_qwerty"), true)
    private val english = Setup("en_qwerty", listOf("en_qwerty"), false)
    private val englishHinglish = Setup("en_qwerty", listOf("en_qwerty", "hi_latn_qwerty"), true)

    /** The swipe controllers, one per layout (the lexicon is built once), and what they deliver to the main thread. */
    private class Swiper(val layout: String) {
        val delivered = LinkedBlockingQueue<Runnable>()
        val geo: LetterKeyGeometry = SwipeTestSupport.geometry(layout).first
        val ctl = SwipeTypingController(
            words = KdicSwipeWordSource(dictionaries),
            guard = OpenNeuralGuard,
            deliver = { delivered.put(it) },
            engineFactory = { SwipeEngine.geometricOnly() },
        ).also {
            it.allowed = true
            it.languageId = layout
            it.onLetterKeys(geo)
        }
    }

    private val swipers = HashMap<String, Swiper>()

    @AfterTest
    fun tearDown() {
        for (s in swipers.values) s.ctl.release()
    }

    private class Rig(val k: HabitsKeyboard, val swiper: Swiper) {
        val logic: InputLogic get() = k.logic
        val text: String get() = k.text
        val bar: List<String> get() = k.bar.map { it.text }

        /** Swipes through the keys of [word] (with the shift on: [shifted]) and hands its words to the keyboard. */
        fun swipe(word: String, shifted: Boolean = false): Rig {
            val c = swiper.ctl
            c.output = SwipeTypingController.Output { k.logic.onSwipeWords(it) }
            val pts = SwipeTestSupport.trace(swiper.geo, word)
            val (x0, y0, t0) = pts.first()
            c.onStrokeStart(x0, y0, t0)
            for (p in pts.subList(1, pts.size - 1)) c.onStrokePoint(p.first, p.second, p.third)
            val last = pts.last()
            assertTrue(c.onStrokeEnd(last.first, last.second, last.third, shifted), "the stroke of \"$word\" is a swipe")
            assertNotNull(swiper.delivered.poll(60, TimeUnit.SECONDS), "the swipe of \"$word\" was decoded").run()
            return this
        }

        fun type(script: String): Rig = also { k.type(script) }

        fun pick(word: String): Rig = also { k.pick(word) }
    }

    private fun rig(
        s: Setup,
        careful: Boolean = false,
        fix: Boolean = true,
        swiped: Boolean = true,
        autoCorrect: Boolean = true,
        store: UserDictionaryStore = PredictionTestSupport.store(),
    ): Rig {
        val k = HabitsKeyboard(store = store, careful = careful, autoCorrect = autoCorrect, language = s.layout)
        k.logic.enabledLanguages = s.enabled
        k.logic.config.mixLanguages = s.mix
        k.logic.config.fixApostrophes = fix
        k.logic.config.fixApostrophesSwipe = swiped
        k.field()
        return Rig(k, swipers.getOrPut(s.layout) { Swiper(s.layout) })
    }

    private fun forEach(setups: List<Setup>, block: (Setup, Boolean) -> Unit) {
        for (s in setups) for (careful in listOf(false, true)) block(s, careful)
    }

    @Test
    fun theSettingIsOnByDefaultAndTheLogicStartsAsIn0125() {
        assertTrue(KaonPrefs.Defaults.FIX_APOSTROPHES_SWIPE)
        assertEquals("fix_apostrophes_swipe", KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE)
        // the logic's own default is 0.1.25's behaviour; the service sets it from the preference
        assertFalse(InputLogic.Config().fixApostrophesSwipe)
    }

    @Test
    fun aSwipedImOnTheHinglishLayoutIsIm() {
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            // 0.1.25: the word as the swipe made it (this is what the owner saw)
            val old = rig(s, careful, swiped = false).swipe("im", shifted = true)
            assertEquals("Im ", old.text, "$s careful=$careful: 0.1.25")
            // now: the contraction, capitalised as a typed "im" is, with the word as swiped next on the strip
            val r = rig(s, careful).swipe("im", shifted = true)
            assertEquals("I'm ", r.text, "$s careful=$careful")
            assertEquals(listOf("I'm", "Im"), r.bar.take(2), "$s careful=$careful: ${r.bar}")
            assertEquals("I'm here ", r.type("here ").text, "$s careful=$careful")
            // in the middle of a sentence, without the shift: "I'm" all the same, as for a typed "im"
            assertEquals("ok I'm ", rig(s, careful).type("ok ").swipe("im").text, "$s careful=$careful")
            assertEquals("mujhe nahi pata but I'm ", rig(s, careful).type("mujhe nahi pata but ").swipe("im").text, "$s careful=$careful")
        }
    }

    @Test
    fun otherFormsThatAlwaysMeanTheContraction() {
        // (on the English layout the swipe's own dictionary already has these with their apostrophe, and 0.1.25 typed them so)
        forEach(listOf(hinglish, hinglishEnglish, english, englishHinglish)) { s, careful ->
            assertEquals("I don't ", rig(s, careful).type("i ").swipe("dont").text, "$s careful=$careful")
            assertEquals("what's ", rig(s, careful).swipe("whats").text, "$s careful=$careful")
            assertEquals("I didn't ", rig(s, careful).type("i ").swipe("didnt").text, "$s careful=$careful")
            assertEquals("you're ", rig(s, careful).swipe("youre").text, "$s careful=$careful")
            assertEquals("it isn't ", rig(s, careful).type("it ").swipe("isnt").text, "$s careful=$careful")
            assertEquals("so I won't ", rig(s, careful).type("so i ").swipe("wont").text, "$s careful=$careful")
            assertEquals("ok I'm ", rig(s, careful).type("ok ").swipe("im").text, "$s careful=$careful")
            // "lets" at the start of a sentence (with the shift there)
            assertEquals("Let's ", rig(s, careful).swipe("lets", shifted = true).text, "$s careful=$careful")
        }
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            // capitalised as swiped with the shift
            assertEquals("Don't ", rig(s, careful).swipe("dont", shifted = true).text, "$s careful=$careful")
            // the verb after its subject stays, with "let's" next on the strip; "wont" after "the" is the noun
            val verb = rig(s, careful).type("he ").swipe("lets")
            assertEquals("he lets ", verb.text, "$s careful=$careful")
            assertEquals("let's", verb.bar.getOrNull(1), "$s careful=$careful: ${verb.bar}")
            assertEquals("the wont ", rig(s, careful).type("the ").swipe("wont").text, "$s careful=$careful")
            // Hinglish words are left alone
            assertEquals("kya hai ", rig(s, careful).type("kya ").swipe("hai").text, "$s careful=$careful")
        }
    }

    @Test
    fun wordsThatAreWordsStayWithTheContractionNextOnTheStrip() {
        val ambiguous = listOf("its" to "it's", "were" to "we're", "well" to "we'll", "hell" to "he'll", "ill" to "I'll")
        forEach(listOf(hinglish, hinglishEnglish, english, englishHinglish)) { s, careful ->
            for ((w, contraction) in ambiguous) {
                val r = rig(s, careful).type("so ").swipe(w)
                // (the decoder may already have put the contraction first on its own; it is never put there by the fix)
                val off = rig(s, careful, swiped = false).type("so ").swipe(w)
                assertEquals(off.text, r.text, "$s careful=$careful \"$w\": not replaced")
                if (r.text == "so $w ") {
                    assertEquals(contraction, r.bar.getOrNull(1), "$s careful=$careful \"$w\": ${r.bar}")
                    // a tap swaps it in, as any swipe alternative
                    assertEquals("so $contraction ", r.pick(contraction).text, "$s careful=$careful")
                }
            }
        }
        // through the real decoder on the Hinglish layout: "were", "well" stay, with the contraction next
        for (s in listOf(hinglish, hinglishEnglish)) {
            val were = rig(s).type("so ").swipe("were")
            assertEquals("so were ", were.text, "$s")
            assertEquals(listOf("were", "we're"), were.bar.take(2), "$s")
            val well = rig(s).type("ok ").swipe("well")
            assertEquals(listOf("well", "we'll"), well.bar.take(2), "$s")
        }
        // "its": this decoder (without its neural model) reads the stroke as "is" first, so the words a swipe of "its" gives on
        // the phone are handed in as the controller hands them: "its" stays, "it's" is next, and the rest of the swipe follows
        for (s in listOf(hinglish, hinglishEnglish)) {
            val r = rig(s).type("so ")
            r.logic.onSwipeWords(listOf("its", "is", "irs"))
            assertEquals("so its ", r.text, "$s")
            assertEquals(listOf("its", "it's", "is"), r.bar, "$s")
            assertEquals("so it's ", r.pick("it's").text, "$s")
        }
    }

    @Test
    fun frenchAndGermanMixesAreAsIn0125() {
        val cases = listOf(
            Setup("en_qwerty", listOf("en_qwerty", "de_qwertz"), true) to listOf("ich bin " to "im", "" to "im"),
            Setup("en_qwerty", listOf("en_qwerty", "fr_azerty"), true) to listOf("la femme " to "dont", "" to "dont"),
            Setup("hi_latn_qwerty", listOf("hi_latn_qwerty", "en_qwerty", "fr_azerty"), true) to listOf("la femme " to "dont"),
            Setup("en_qwerty", listOf("en_qwerty", "hi_latn_qwerty", "de_qwertz"), true) to listOf("ich bin " to "im", "" to "im"),
            Setup("de_qwertz", listOf("de_qwertz", "en_qwerty"), true) to listOf("ich bin " to "im", "" to "im"),
            Setup("fr_azerty", listOf("fr_azerty", "en_qwerty"), true) to listOf("la femme " to "dont"),
            Setup("de_qwertz", listOf("de_qwertz"), false) to listOf("ich bin " to "im"),
        )
        for ((s, swipes) in cases) for (careful in listOf(false, true)) for ((before, w) in swipes) {
            val shifted = before.isEmpty()
            val on = rig(s, careful).type(before).swipe(w, shifted)
            val off = rig(s, careful, swiped = false).type(before).swipe(w, shifted)
            assertEquals(off.text, on.text, "$s careful=$careful: \"$before\" + $w")
            assertEquals(off.bar, on.bar, "$s careful=$careful: \"$before\" + $w")
        }
        // on the Hinglish layout the French word itself is kept
        assertEquals("la femme dont ", rig(cases[2].first).type("la femme ").swipe("dont").text)
    }

    @Test
    fun backspaceStillTakesTheSwipeBackAndTheStripStillSwaps() {
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            val r = rig(s, careful).type("ok ").swipe("im")
            assertEquals("ok I'm ", r.text, "$s careful=$careful")
            r.logic.onDelete(0)
            assertEquals("ok ", r.text, "$s careful=$careful: one backspace takes the swiped word and its space")
            // taking the swipe back is no answer about the apostrophe: the next swipe fixes it again
            assertEquals("ok I'm ", r.swipe("im").text, "$s careful=$careful")
            // the word as swiped, picked on the strip, is kept
            assertEquals("ok im ", r.pick("im").text, "$s careful=$careful")
            // and the contraction can be swapped back in
            assertEquals("ok I'm ", r.pick("I'm").text, "$s careful=$careful")
        }
    }

    @Test
    fun aFixTakenBackOnTheStripAndThenSwappedInAgainIsNotRemembered() {
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            val r = rig(s, careful).type("ok ").swipe("im")
            assertEquals("ok im ", r.pick("im").text, "$s careful=$careful")
            assertEquals("ok I'm ", r.pick("I'm").text, "$s careful=$careful")
            // the user ended with the fix: it is made again, and nothing about it is remembered
            assertEquals("ok I'm I'm ", r.swipe("im").text, "$s careful=$careful")
            for (language in listOf("hi-latn", "en")) assertEquals(0, r.k.store.dictionary(language).revertedCount, "$s careful=$careful $language")
            // the word as swiped picked, then the swipe taken back by backspace: the word is gone, nothing is remembered
            val gone = rig(s, careful).type("ok ").swipe("im").pick("im")
            gone.logic.onDelete(0)
            assertEquals("ok ", gone.text, "$s careful=$careful")
            assertEquals("ok I'm ", gone.swipe("im").text, "$s careful=$careful")
            assertEquals(0, gone.k.store.dictionary("hi-latn").revertedCount, "$s careful=$careful")
            // the word as swiped picked and kept (the next word typed): remembered, as before
            val kept = rig(s, careful).type("ok ").swipe("im").pick("im").type("here ")
            assertEquals("ok im here ", kept.text, "$s careful=$careful")
            assertEquals("im ", kept.type("im ").text.takeLast(3), "$s careful=$careful: not fixed again")
        }
    }

    @Test
    fun whereATypedWordIsNotCorrectedASwipedOneIsNotEither() {
        // glued to the token before it ("x/im", "a-dont"), after an opening bracket (which a typed word is corrected after), and
        // after code with Careful auto-correct: the swipe does what typing the word does
        val cases = listOf("x/" to "im", "a-" to "dont", "(" to "dont", "my_var = " to "dont", "git --force " to "im")
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            for ((before, w) in cases) {
                val typed = rig(s, careful).type("$before$w ").text
                val swiped = rig(s, careful).type(before).swipe(w).text
                assertEquals(typed, swiped, "$s careful=$careful: \"$before\" + $w")
            }
            assertEquals("x/im ", rig(s, careful).type("x/").swipe("im").text, "$s careful=$careful")
            val bracket = rig(s, careful).type("(").swipe("dont")
            assertEquals("(don't ", bracket.text, "$s careful=$careful")
        }
        // with Careful auto-correct, after text that looks like code, nothing is put in by itself; the contraction is offered
        val code = rig(hinglish, careful = true).type("my_var = ").swipe("dont")
        assertTrue(code.text.endsWith(" dont "), code.text)
        assertEquals("don't", code.bar.getOrNull(1), code.bar.toString())
    }

    @Test
    fun theUsersOwnCorrectionStillWinsAsOnSpace() {
        for (s in listOf(hinglish, hinglishEnglish)) for (careful in listOf(false, true)) {
            fun taught(): Rig {
                val r = rig(s, careful)
                val d = r.k.store.dictionary("hi-latn")
                repeat(3) { d.learnCorrection("dont", "dot") }
                r.k.store.changed("hi-latn")
                assertEquals("dot", d.correctionFor("dont"))
                return r
            }
            // typed: the user's pair is offered over the contraction, and "dont" (a word of the dictionary) stays
            val typed = taught().type("i dont ").text
            val swiped = taught().type("i ").swipe("dont")
            assertEquals(typed, swiped.text, "$s careful=$careful")
            assertEquals("I dont ", swiped.text, "$s careful=$careful")
            assertEquals("dot", swiped.bar.getOrNull(1), "$s careful=$careful: ${swiped.bar}")
        }
    }

    @Test
    fun theWordAsSwipedPickedOnTheStripIsRememberedLikeAnUndoneFix() {
        forEach(listOf(hinglish, hinglishEnglish)) { s, careful ->
            val r = rig(s, careful).type("ok ").swipe("im")
            assertEquals("ok I'm ", r.text, "$s careful=$careful")
            assertEquals("ok im ", r.pick("im").text, "$s careful=$careful")
            // not fixed again: the word as swiped goes in, the contraction is next on the strip
            r.swipe("im")
            assertEquals("ok im im ", r.text, "$s careful=$careful: the fix the user took back is not made again")
            assertEquals("I'm", r.bar.getOrNull(1), "$s careful=$careful: ${r.bar}")
            // and a typed "im" is not fixed either: one memory for both
            assertEquals("ok im im im ", r.type("im ").text, "$s careful=$careful")
            // nor in a new field
            r.k.field()
            assertEquals("im ", r.swipe("im").text, "$s careful=$careful: in a new field")
        }
    }

    /** What the keyboard has learned for [language], all of it: words and their boosts, pairs, corrections, undone ones. */
    private fun learnt(r: Rig, language: String): List<Int> {
        val d = r.k.store.dictionary(language)
        return listOf(d.wordCount, d.bigramTotal, d.correctionCount, d.revertedCount, d.learnedWords().size)
    }

    @Test
    fun aPrivateFieldFixesButLearnsAndRemembersNothing() {
        val normal = rig(hinglishEnglish).type("ok ").swipe("im").pick("im")
        normal.k.field()
        assertTrue(normal.k.store.dictionary("hi-latn").revertedCount > 0, "a normal field remembers the fix taken back")

        val incognito = rig(hinglishEnglish)
        incognito.k.field(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        incognito.type("ok ").swipe("im")
        assertEquals("ok I'm ", incognito.text, "the fix is made in an incognito field")
        incognito.pick("im")
        assertEquals("ok im ", incognito.text)
        incognito.k.field()
        for (language in listOf("hi-latn", "en")) {
            assertEquals(listOf(0, 0, 0, 0, 0), learnt(incognito, language), "incognito: nothing learned or remembered in $language")
        }
        assertEquals("I'm ", incognito.swipe("im", shifted = true).text, "a normal field still fixes it")

        // a password field types no swiped words at all, as before
        val password = rig(hinglishEnglish)
        password.k.field(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        password.swipe("im")
        assertEquals("", password.text)
    }

    @Test
    fun withAutoCorrectOffTheContractionIsOnlyOffered() {
        for (s in listOf(hinglish, english)) {
            val r = rig(s, autoCorrect = false).type("ok ").swipe("im")
            val off = rig(s, autoCorrect = false, swiped = false).type("ok ").swipe("im")
            assertEquals(off.text, r.text, "$s: nothing is put in by itself")
            if (r.text == "ok im ") assertEquals("I'm", r.bar.getOrNull(1), "$s: ${r.bar}")
        }
    }

    @Test
    fun eitherSwitchOffIsExactly0125() {
        for (s in listOf(hinglish, hinglishEnglish, english, englishHinglish)) for (careful in listOf(false, true)) {
            for ((fix, swiped) in listOf(true to false, false to true, false to false)) {
                for ((before, w) in listOf("" to "im", "ok " to "im", "so " to "its", "i " to "dont", "" to "lets", "he " to "lets")) {
                    val shifted = before.isEmpty()
                    val r = rig(s, careful, fix = fix, swiped = swiped).type(before).swipe(w, shifted)
                    // what 0.1.25 did: the swipe's own words, the best one committed
                    val raw = rawWords(s.layout, w, shifted)
                    assertTrue(r.text.endsWith(" " + raw.first() + " ") || r.text == raw.first() + " ", "$s careful=$careful fix=$fix swiped=$swiped: $w gave \"${r.text}\", the swipe $raw")
                    assertEquals(raw, r.bar, "$s careful=$careful fix=$fix swiped=$swiped: $w")
                }
            }
        }
    }

    /** What [r] has learned and remembered, in every language it may write to. */
    private fun learnedState(r: Rig): List<Any> = listOf("hi-latn", "en").flatMap { language ->
        val d = r.k.store.dictionary(language)
        listOf(learnt(r, language), d.learnedWords(), d.revertedPairs(), d.correctionPairs())
    }

    @Test
    fun eitherSwitchOffLearnsAndUndoesExactlyAs0125() {
        // both off is 0.1.25's code path itself (the switch is read before anything else); each switch off alone is the same
        for (s in listOf(hinglish, hinglishEnglish, english)) for (careful in listOf(false, true)) {
            fun run(fix: Boolean, swiped: Boolean): List<Any> {
                val r = rig(s, careful, fix = fix, swiped = swiped)
                val seen = ArrayList<Any>()
                r.type("ok ").swipe("im")
                seen.add(r.text); seen.add(r.bar)
                r.logic.onDelete(0) // backspace right after takes the swipe back
                seen.add(r.text)
                r.swipe("im").pick(r.bar[1]) // swapped on the strip
                seen.add(r.text)
                r.type("here ").swipe("dont", shifted = false)
                seen.add(r.text); seen.add(r.bar)
                r.k.field()
                seen.add(learnedState(r))
                return seen
            }
            val old = run(fix = false, swiped = false)
            assertEquals(old, run(fix = true, swiped = false), "$s careful=$careful: the swipe switch off")
            assertEquals(old, run(fix = false, swiped = true), "$s careful=$careful: the fix off")
        }
    }

    /** The words the swipe of [word] gives on [layout], straight from the controller (no keyboard). */
    private fun rawWords(layout: String, word: String, shifted: Boolean): List<String> {
        val s = swipers.getOrPut(layout) { Swiper(layout) }
        var got: List<String>? = null
        s.ctl.output = SwipeTypingController.Output { got = it }
        val pts = SwipeTestSupport.trace(s.geo, word)
        val (x0, y0, t0) = pts.first()
        s.ctl.onStrokeStart(x0, y0, t0)
        for (p in pts.subList(1, pts.size - 1)) s.ctl.onStrokePoint(p.first, p.second, p.third)
        val last = pts.last()
        assertTrue(s.ctl.onStrokeEnd(last.first, last.second, last.third, shifted))
        assertNotNull(s.delivered.poll(60, TimeUnit.SECONDS)).run()
        return assertNotNull(got).take(3)
    }

    private companion object {
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
    }
}
