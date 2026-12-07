package io.github.namanwtf.kaon.prediction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The typing replay ([FlickReplay]) of the rule of 0.1.7 and of the current one, printed and written to
 * `build/reports/prediction/flick-replay.txt`, with 20 moments as text screens (`flick-screens.md`) to read as a user would;
 * and guards on what the current rule must keep doing on the held-out text.
 */
class FlickReplayTest {
    private val dict = TestDicts.load("en")
    private val engine = TestDicts.engine("en")

    /** The flick words of 0.1.7 with letters typed: 0.1 % for any number of letters, names and abbreviations allowed. */
    private val v017 = TestDicts.engine(
        "en",
        config = PredictionConfig(flickMinTyped = 0.001f, flickMinTypedMore = 0.001f, flickTypedPlainWords = false),
    )

    private fun reportDir() = File(System.getProperty("kaon.reportDir") ?: "build").also { it.mkdirs() }

    @Test fun replay() {
        val mass = FlickReplay.PrefixMass(dict)
        val corpora = FlickReplay.corpora()
        val before = corpora.map { FlickReplay.run(v017, dict, it, mass) }
        val after = corpora.map { FlickReplay.run(engine, dict, it, mass) }
        val text = FlickReplay.format("0.1.7", before) + FlickReplay.format("now", after)
        println(text)
        reportDir().resolve("flick-replay.txt").writeText(text)
        reportDir().resolve("flick-screens.md").writeText(FlickReplay.screens(FlickReplay.moments(corpora, 20), v017, engine))

        for ((b, a) in before.zip(after)) {
            val name = a.corpus.name
            // the strip is not changed by the flick words: the same words for the same letters
            for (row in 0..4) {
                assertEquals(b.rows[row].stripTop1, a.rows[row].stripTop1, name)
                assertEquals(b.rows[row].stripTop3, a.rows[row].stripTop3, name)
            }
            for (row in 1..2) {
                val what = "$name, ${FlickReplay.BUCKETS[row - 1]}: ${a.rows[row].wrongRate} vs ${b.rows[row].wrongRate}, hit ${a.rows[row].hitRate} vs ${b.rows[row].hitRate}"
                // with 1 or 2 letters typed: a third (2 letters: a fifth) fewer keys that show another word than the one
                // being typed, most of the hits kept, at most 3 keys with a word, and almost no word that has nothing to
                // recommend it (0.1.7: about 7 keys, 4 to 6 of them such words)
                assertTrue(a.rows[row].wrongRate <= b.rows[row].wrongRate * (if (row == 1) 0.67 else 0.8), what)
                assertTrue(a.rows[row].hitRate >= b.rows[row].hitRate - 12.0, what)
                assertTrue(a.rows[row].keysPer <= 3.0, "$what: keys ${a.rows[row].keysPer}")
                assertTrue(a.rows[row].noisePer <= 0.5, "$what: noise ${a.rows[row].noisePer}")
            }
            for (row in 3..4) assertTrue(a.rows[row].wrongRate <= b.rows[row].wrongRate, "$name, ${FlickReplay.BUCKETS[row - 1]}")
        }
    }
}
