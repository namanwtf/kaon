package io.github.namanwtf.kaon.prediction

import kotlin.test.Test

/**
 * Tuning of the flick-up words with letters typed, on the development text only (the first 40 % of the play and the first
 * chat set). Runs only with -Pkaon.tune=typed; prints hit, keys, noise and wrong per letters typed for each variant.
 */
class FlickTypedTuning {
    private class Pos(val typed: String, val previous: String?, val target: String, val bucket: Int, val strip: List<Suggestion>,
                      val stripTexts: List<String>, val pairs: List<BigramFollower>?)

    @Test fun tune() {
        if (System.getProperty("kaon.tune") != "typed") return
        val dict = TestDicts.load("en")
        val mass = FlickReplay.PrefixMass(dict)
        val base = TestDicts.engine("en")
        val corpora = listOf("play dev" to FlickEvaluation.playDev().sentences, "chat dev" to FlickEvaluation.chat())
        val sets = corpora.map { (name, sentences) ->
            val list = ArrayList<Pos>()
            for (s in sentences) for ((i, original) in s.withIndex()) {
                val word = original.lowercase()
                val previous = if (i == 0) null else s[i - 1]
                val pairs = previous?.let { dict.followersOf(it.lowercase()) }
                for (k in 1 until word.length) {
                    if (!word[k].isLetter()) continue
                    val typed = original.substring(0, k)
                    val strip = base.predict(typed, previous, 3, atSentenceStart = previous == null).suggestions
                    list += Pos(typed, previous, word, minOf(k, 4), strip, strip.map { it.text.lowercase().replace('’', '\'') }, pairs)
                }
            }
            name to list
        }
        val shareCache = HashMap<String, Double>()
        fun relevant(p: Pos, t: String): Boolean {
            if (t == p.target || t in p.stripTexts) return true
            if (shareCache.getOrPut(t + "|" + p.typed.lowercase()) { mass.share(t, p.typed) } >= FlickReplay.UNIGRAM_SHARE) return true
            val pairs = p.pairs ?: return false
            val tf = FlickReplay.fold(p.typed)
            val m = pairs.filter { FlickReplay.fold(it.word).startsWith(tf) }.sumOf { it.probability.toDouble() }
            return m > 0 && (pairs.firstOrNull { it.word.lowercase() == t }?.probability ?: 0f) / m >= FlickReplay.PAIR_SHARE
        }

        val variants = ArrayList<Pair<String, Pair<PredictionConfig, Int>>>()
        val spec = System.getProperty("kaon.split").orEmpty()
        fun cfg(t1: Float, t2: Float = t1, plain: Boolean = true) = PredictionConfig(
            flickMinTyped = t1, flickMinTypedMore = t2, flickTypedPlainWords = plain,
        )
        // the rule of 0.1.7, then the variants measured (the ones not kept, a share of the best word's estimate, a larger
        // weight of the word pairs with letters typed, no word only one letter longer than the typed letters, were measured
        // with code no longer here: none did better than the plain threshold; see tools/dicts/README.md)
        variants += "0.1.7" to (cfg(0.001f, plain = false) to 1)
        if (spec == "" || spec == "threshold") for (t in listOf(0.005f, 0.01f, 0.02f, 0.03f, 0.05f, 0.08f)) variants += "t=$t" to (cfg(t) to 1)
        if (spec == "plain") for (plain in listOf(false, true)) variants += "t=0.02 plain=$plain" to (cfg(0.02f, plain = plain) to 1)
        if (spec == "strip") for (sw in listOf(1, 2)) for (t in listOf(0.01f, 0.02f)) variants += "t=$t strip=$sw" to (cfg(t) to sw)
        if (spec == "final") {
            val a = System.getProperty("kaon.debug").orEmpty().split(",").map { it.toFloat() }
            variants += "final" to (cfg(a[0], a[1]) to 1)
        }
        if (spec == "default") variants += "default" to (PredictionConfig() to 1)

        for ((label, v) in variants) {
            val (config, sw) = v
            val engine = TestDicts.engine("en", config = config)
            val sb = StringBuilder("$label\n")
            for ((name, list) in sets) {
                val pos = IntArray(5); val hit = IntArray(5); val keys = IntArray(5); val noise = IntArray(5); val wrong = IntArray(5)
                for (p in list) {
                    val texts = FlickReplay.keys(engine, p.typed, p.previous, p.strip, sw)
                    val b = p.bucket
                    pos[b]++
                    keys[b] += texts.size
                    if (p.target in texts) hit[b]++
                    val k = p.typed.length
                    val on = texts.firstOrNull { it.length > k && it[k] == p.target[k] }
                    if (on != null && on != p.target) wrong[b]++
                    noise[b] += texts.count { !relevant(p, it) }
                }
                sb.append("   %-9s".format(name))
                for (b in 1..4) sb.append("| %d: hit %5.1f keys %4.1f noise %4.2f wrong %5.1f ".format(b, 100.0 * hit[b] / pos[b], keys[b].toDouble() / pos[b], noise[b].toDouble() / pos[b], 100.0 * wrong[b] / pos[b]))
                sb.append('\n')
            }
            print(sb)
            System.out.flush()
        }
    }
}
