package io.github.namanwtf.kaon.keyboard.touch

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The honest result of "Learn how you type" (see [TouchReplay] for how it is measured). Numbers are printed; the assertions hold
 * the claims: a biased thumb is clearly helped, an unbiased typist is not made worse, and the inner screen keeps its own model.
 */
class TouchReplayTest {
    private val training = TouchReplay.training()
    private val heldOut = TouchReplay.heldOut()

    private class Row(
        val label: String, val before: TouchReplay.Result, val after: TouchReplay.Result,
        /** Occurrences of slips whose taps were learned, and slips the learned words now hold (written in lower case). */
        val slipsTaught: Int = 0, val slipsLearned: Int = 0,
    )

    private object SwipeTestSupportBridge {
        private val names = heldOutNames()
        fun isWord(w: String) = io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport.englishDictionary.contains(w.lowercase()) || w.lowercase() in names
        private fun heldOutNames(): Set<String> = (TouchReplay.training() + TouchReplay.heldOut()).flatten().toSet()
    }

    private fun run(
        board: TouchReplay.Board, typist: TouchReplay.Typist, model: TouchModel = TouchModel { 20000L }, trainWords: Int = Int.MAX_VALUE,
        correction: Boolean = true, autoCorrect: Boolean = true, teaches: TouchReplay.Teaches = TouchReplay.Teaches.DICTIONARY_OR_CONFIRMED,
        label: String? = null,
    ): Row {
        val touch = TouchKeys(model)
        // the same taps before and after: the same seed for the held-out text
        val before = TouchReplay.type(board, TouchKeys(TouchModel { 20000L }), typist, heldOut, Random(typist.seed), learn = false, measureCorrection = correction)
        val user = io.github.namanwtf.kaon.prediction.UserDictionary(true) { 20000L }
        val trained = TouchReplay.type(
            board, touch, typist, training, Random(typist.seed + 1000), learn = true, maxWords = trainWords, autoCorrect = autoCorrect,
            teaches = teaches, user = user,
        )
        val after = TouchReplay.type(board, touch, typist, heldOut, Random(typist.seed), learn = false, measureCorrection = correction)
        val slips = user.learnedWords().count { !SwipeTestSupportBridge.isWord(it) }
        return Row(label ?: "${board.name}, ${typist.name}", before, after, trained.slipsTaught, slips)
    }

    private fun report(rows: List<Row>) {
        println("== Learn how you type: held-out text (%d words)".format(rows.first().before.words))
        println("  %-74s %9s %9s %9s %9s %9s %9s".format("", "keys% 018", "keys% new", "words 018", "words new", "+fix 018", "+fix new"))
        for (r in rows) {
            println(
                "  %-74s %9.2f %9.2f %9.1f %9.1f %9.1f %9.1f".format(
                    r.label, r.before.letterError, r.after.letterError, r.before.wordAccuracy, r.after.wordAccuracy,
                    r.before.correctedAccuracy, r.after.correctedAccuracy,
                ),
            )
        }
    }

    @Test
    fun aThumbThatLandsLowAndRightIsHelpedAndAnUnbiasedTypistIsNotHurt() {
        val outer = TouchReplay.outer()
        val rows = ArrayList<Row>()
        val biased = listOf(
            TouchReplay.Typist("thumb +15 % right, +20 % low", 0.15f, 0.20f, seed = 11),
            TouchReplay.Typist("thumb +20 % right, +25 % low", 0.20f, 0.25f, seed = 12),
            TouchReplay.Typist("thumb +25 % right, +15 % low", 0.25f, 0.15f, seed = 13),
        )
        for (t in biased) rows += run(outer, t)
        val unbiased = listOf(
            TouchReplay.Typist("unbiased, noise 20 %", 0f, 0f, seed = 21),
            TouchReplay.Typist("unbiased, noise 30 %", 0f, 0f, 0.3f, 0.3f, seed = 22),
            TouchReplay.Typist("unbiased, noise 12 %", 0f, 0f, 0.12f, 0.12f, seed = 23),
        )
        val unbiasedRows = unbiased.map { run(outer, it) }
        rows += unbiasedRows
        report(rows)
        for (r in rows.take(biased.size)) {
            assertTrue(r.after.letterError < r.before.letterError * 0.6, "${r.label}: ${r.before.letterError} -> ${r.after.letterError}")
            assertTrue(r.after.correctedAccuracy > r.before.correctedAccuracy, "${r.label}: words after correction ${r.before.correctedAccuracy} -> ${r.after.correctedAccuracy}")
        }
        for (r in unbiasedRows) {
            assertTrue(r.after.letterError <= r.before.letterError + 0.3, "${r.label} is made worse: ${r.before.letterError} -> ${r.after.letterError}")
        }
    }

    /**
     * With auto-correction off (the setting, or a name field) a slip left in the text went in "as typed". Learning from it taught
     * the keyboard to make the same slip again (the first version: an unbiased typist got worse); learning only from real words
     * does not.
     */
    @Test
    fun withAutoCorrectOffSlipsLeftInTheTextTeachNothing() {
        val outer = TouchReplay.outer()
        val rows = ArrayList<Row>()
        val typists = listOf(
            TouchReplay.Typist("unbiased, noise 20 %", 0f, 0f, seed = 21),
            TouchReplay.Typist("unbiased, noise 30 %", 0f, 0f, 0.3f, 0.3f, seed = 22),
            TouchReplay.Typist("thumb +20 % right, +25 % low", 0.20f, 0.25f, seed = 12),
        )
        val fixed = ArrayList<Row>()
        val learnedPath = ArrayList<Row>()
        for (t in typists) {
            rows += run(outer, t, correction = false, autoCorrect = false, teaches = TouchReplay.Teaches.ANY_WORD, label = "auto-correct off, ${t.name}, any word (first version)")
            val l = run(outer, t, correction = false, autoCorrect = false, teaches = TouchReplay.Teaches.DICTIONARY_OR_LEARNED, label = "auto-correct off, ${t.name}, dictionary or learned (918da1a)")
            rows += l
            learnedPath += l
            val r = run(outer, t, correction = false, autoCorrect = false, label = "auto-correct off, ${t.name}, dictionary or confirmed")
            rows += r
            fixed += r
        }
        report(rows)
        for (r in rows) println("  %-74s slips learned as words %4d, slip occurrences taught %4d".format(r.label, r.slipsLearned, r.slipsTaught))
        for (r in fixed) assertEquals(0, r.slipsTaught, "${r.label}: no slip teaches")
        assertTrue(learnedPath[1].slipsTaught > 0, "the replay does show the fault of learning from any learned word")
        assertTrue(fixed[0].after.letterError <= fixed[0].before.letterError + 0.3, "unbiased, noise 20 %: ${fixed[0].before.letterError} -> ${fixed[0].after.letterError}")
        assertTrue(fixed[1].after.letterError <= fixed[1].before.letterError + 0.3, "unbiased, noise 30 %: ${fixed[1].before.letterError} -> ${fixed[1].after.letterError}")
        assertTrue(fixed[2].after.letterError < fixed[2].before.letterError * 0.6, "a biased thumb is still helped")
        assertTrue(rows[0].after.letterError > rows[0].before.letterError + 0.5, "the replay does show the first version's fault")
    }

    @Test
    fun learningCurveOnTheOuterScreen() {
        val outer = TouchReplay.outer()
        val typist = TouchReplay.Typist("thumb +20 % right, +20 % low", 0.20f, 0.20f, seed = 31)
        println("== learning curve, " + typist.name + ", outer screen (letters pressing another key, held-out text)")
        var last = Double.MAX_VALUE
        for (n in listOf(0, 50, 150, 400, 1000, 3000, 9000)) {
            val r = run(outer, typist, trainWords = n, correction = false)
            println("  after %5d training words: %.2f %% (0.1.8: %.2f %%)".format(n, r.after.letterError, r.before.letterError))
            if (n == 0) assertEquals(r.before.letterError, r.after.letterError, 1e-9, "nothing learned yet: exactly 0.1.8")
            assertTrue(r.after.letterError <= last + 0.5, "the error does not climb back while learning")
            last = r.after.letterError
        }
    }

    @Test
    fun theInnerScreenHasItsOwnModel() {
        val outer = TouchReplay.outer()
        val inner = TouchReplay.inner()
        val model = TouchModel { 20000L }
        // the outer screen is typed on with a thumb low and right; the inner one with two hands, without a bias
        run(outer, TouchReplay.Typist("thumb", 0.2f, 0.22f, seed = 41), model, correction = false)
        val two = TouchReplay.Typist("two hands, unbiased", 0f, 0f, seed = 42)
        val coldInner = TouchReplay.type(inner, TouchKeys(TouchModel { 20000L }), two, heldOut, Random(42), learn = false)
        val innerWithOuterLearned = TouchReplay.type(inner, TouchKeys(model), two, heldOut, Random(42), learn = false)
        println("== inner screen, unbiased typist: %.2f %% cold, %.2f %% with the outer screen's thumb learned".format(coldInner.letterError, innerWithOuterLearned.letterError))
        assertEquals(coldInner.wrongLetters, innerWithOuterLearned.wrongLetters, "what the outer screen learned does not touch the inner one")
        assertEquals(listOf("en_qwerty|w416"), model.profileNames, "the outer screen's profile, named by its layout and width class")
        // and the inner screen learns its own bias
        val innerTypist = TouchReplay.Typist("inner, thumbs +15 % low", 0f, 0.15f, seed = 43)
        val r = run(inner, innerTypist, model, correction = false)
        println("== inner screen, " + innerTypist.name + ": %.2f %% -> %.2f %%".format(r.before.letterError, r.after.letterError))
        assertEquals(listOf("en_qwerty|w416", "en_qwerty|w608"), model.profileNames)
        assertTrue(r.after.letterError < r.before.letterError)
    }
}
