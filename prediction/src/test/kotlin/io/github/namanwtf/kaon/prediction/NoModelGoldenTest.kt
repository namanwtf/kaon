package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Without a "Better suggestions" model (docs/PREDICTION_PACKS.md) the engine answers exactly as 0.1.33 did: every next-word
 * question, completion and correction over held-out sentences of four languages, with a few learned pairs, is compared with
 * the answers 0.1.33's engine gave (`golden/no-model-v0.1.33.txt`, written by this test run on 0.1.33's sources). The words
 * before are also given as the context a model would use, and a model of another language is passed: neither may change
 * anything.
 *
 * To write the file again (only from 0.1.33's sources): -Pkaon.debug=write-golden.
 */
class NoModelGoldenTest {
    private val golden = "/golden/no-model-v0.1.33.txt"

    @Test
    fun withoutAModelTheAnswersAreThoseOf0133() {
        val got = answers()
        if (System.getProperty("kaon.debug") == "write-golden") {
            val f = File("src/test/resources$golden")
            f.parentFile.mkdirs()
            f.writeText(got)
            return
        }
        val want = javaClass.getResourceAsStream(golden)!!.bufferedReader().readText()
        val a = want.lines()
        val b = got.lines()
        for (i in 0 until minOf(a.size, b.size)) assertEquals(a[i], b[i], "line ${i + 1}")
        assertEquals(a.size, b.size)
    }

    private fun answers(): String {
        val out = StringBuilder()
        val other = javaClass.getResourceAsStream("/kdlm/tiny.kdlm")?.use { KdlmModel.read(it.readBytes()) } // language "xx"
        for (lang in listOf("en", "de", "fr", "es")) {
            val user = UserDictionary()
            val sentences = javaClass.getResourceAsStream("/bench/cv_$lang.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }.take(40)
            val engine = PredictionEngine(listOf(TestDicts.load(lang)), user, TestDicts.qwerty, PredictionConfig(), model = other)
            for ((n, s) in sentences.withIndex()) {
                val words = WORD.findAll(s).map { it.value }.toList()
                for ((i, w) in words.withIndex()) {
                    val prev = words.getOrNull(i - 1)
                    val context = words.subList(maxOf(0, i - 2), i)
                    out.append("$lang $n $i next ").append(show(engine.nextWords(prev, 3, context = context))).append('\n')
                    for (k in 1..minOf(3, w.length)) {
                        val p = engine.predict(w.take(k), prev, 3, i == 0, null, 0, context)
                        out.append("$lang $n $i ${w.take(k)} ").append(show(p)).append('\n')
                    }
                    if (w.length >= 4) {
                        val typo = w.substring(0, 1) + w[2] + w[1] + w.substring(3)
                        out.append("$lang $n $i $typo ").append(show(engine.predict(typo, prev, 3, i == 0, null, 0, context))).append('\n')
                    }
                }
                // what the user typed is learned as the keyboard learns it, so the user's pairs count from the next sentence on
                if (n % 3 == 0) for (i in 1 until words.size) user.learnBigram(words[i - 1], words[i])
            }
        }
        return out.toString()
    }

    private fun show(list: List<Suggestion>) = list.joinToString(" ") { "${it.text}:%.4f".format(java.util.Locale.ROOT, it.score) }

    private fun show(p: Prediction) = show(p.suggestions) + " | " + (p.autoCorrect?.text ?: "-") + " " + p.typedIsValid

    private companion object {
        val WORD = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*")
    }
}
