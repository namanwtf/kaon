package io.github.namanwtf.kaon.ime.swipe

import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LayoutSource
import io.github.namanwtf.kaon.keyboard.LetterKeyGeometry
import io.github.namanwtf.kaon.ime.DictionarySource
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.prediction.KdicDictionary
import java.io.File
import java.io.InputStream

/** The shipped layouts and word lists, read from the module's source tree, and a way to lay a keyboard out on the JVM. */
object SwipeTestSupport {
    private val layoutDir = File("src/main/assets/layouts")
    private val dictDir = File("src/main/assets/dicts")

    /** The shipped dictionaries, read from the module's source tree. */
    val dictionaries = KdicDictionaries(object : DictionarySource {
        override fun has(language: String) = File(dictDir, "$language.kdic").isFile
        override fun open(language: String): InputStream = File(dictDir, "$language.kdic").inputStream()
        override fun openShorthand(): InputStream = File("src/main/assets/shorthand/shorthand.txt").inputStream()
        override fun openOlderPairs(language: String): InputStream? =
            File(dictDir, "older/$language.kdp").takeIf { it.isFile }?.inputStream()
    })

    val englishDictionary: KdicDictionary by lazy { KdicDictionary.read(File(dictDir, "en.kdic").readBytes()) }

    /** The 2000 most frequent English swipe words: a small lexicon that keeps the controller tests quick. */
    val englishWords: List<Pair<String, Int>> by lazy { KdicSwipeWordSource.words(englishDictionary).take(2000) }

    val repo = LayoutRepository(object : LayoutSource {
        override fun ids() = layoutDir.listFiles { f -> f.name.endsWith(".layout") }!!.map { it.name.removeSuffix(".layout") }.sorted()
        override fun read(id: String): String? = File(layoutDir, "$id.layout").takeIf { it.exists() }?.readText(Charsets.UTF_8)
    })

    /** A phone-ish 1080 px wide keyboard: rows of 150 px, gaps of 10 px. */
    fun geometry(languageId: String = "en_qwerty", layer: LayerKind = LayerKind.LETTERS): Pair<LetterKeyGeometry, KeyboardGeometry> {
        val layout = repo.resolve(languageId, layer, FieldVariant.TEXT, false)
        val g = KeyboardGeometry()
        g.layout(layout, 1080f, 0f, 1080f, 150f, 10f, 10f, 6f, 8f)
        val idx = layout.keys.indices.filter { layout.keys[it].type == KeyType.LETTER }
        val geo = LetterKeyGeometry(
            letters = idx.map { layout.keys[it].text },
            left = FloatArray(idx.size) { g.left[idx[it]] },
            top = FloatArray(idx.size) { g.top[idx[it]] },
            right = FloatArray(idx.size) { g.right[idx[it]] },
            bottom = FloatArray(idx.size) { g.bottom[idx[it]] },
            viewWidth = 1080f,
            viewHeight = 700f,
            layoutId = layout.id,
            // as KeyboardView publishes them: the shifted text, then the long-press characters
            alternates = idx.map { i -> layout.keys[i].let { k -> if (k.shiftedText != k.text) listOf(k.shiftedText) + k.popups else k.popups } },
        )
        return geo to g
    }

    /** Centre of the key for [letter] in [geo]. */
    fun centre(geo: LetterKeyGeometry, letter: Char): Pair<Float, Float> {
        val i = geo.letters.indexOf(letter.toString())
        require(i >= 0) { "no key $letter" }
        return (geo.left[i] + geo.right[i]) / 2f to (geo.top[i] + geo.bottom[i]) / 2f
    }

    /** Points of a finger moving through the centres of the keys of [word], 8 points per segment, 12 ms apart. */
    fun trace(geo: LetterKeyGeometry, word: String, t0: Long = 1000L): List<Triple<Float, Float, Long>> {
        val centres = word.map { centre(geo, it) }.fold(ArrayList<Pair<Float, Float>>()) { acc, c ->
            if (acc.lastOrNull() != c) acc += c
            acc
        }
        val out = ArrayList<Triple<Float, Float, Long>>()
        var t = t0
        out += Triple(centres[0].first, centres[0].second, t)
        for (s in 1 until centres.size) {
            val (ax, ay) = centres[s - 1]
            val (bx, by) = centres[s]
            for (k in 1..8) {
                t += 12
                out += Triple(ax + (bx - ax) * k / 8f, ay + (by - ay) * k / 8f, t)
            }
        }
        return out
    }
}
