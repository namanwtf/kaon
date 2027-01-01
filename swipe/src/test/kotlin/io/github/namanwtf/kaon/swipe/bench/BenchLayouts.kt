/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

import io.github.namanwtf.kaon.swipe.SwipeKeyFolds
import io.github.namanwtf.kaon.swipe.SwipeLayout
import java.io.File

/**
 * The letter keys of the app's layout files (`app/src/main/assets/layouts/<name>.layout`) for the swipe bench, read roughly:
 * the first three rows after `---`, rows of equal height, each key as wide as its weight (`*1.5`, `{gap:0.5}`) over the row's
 * total. The keyboard's own geometry (key gaps, the number row, the space row) is not modelled; the encoder works in the
 * frame of the letter keys, so only their relative places matter.
 */
object BenchLayouts {
    val dir: File = listOf("../app/src/main/assets/layouts", "app/src/main/assets/layouts").map(::File).first { it.isDirectory }

    /** The layout names that type letters (not symbols, numbers or the phone pad), sorted. */
    fun letterLayouts(): List<String> = dir.listFiles()!!.map { it.name.removeSuffix(".layout") }.filter { load(it) != null }.sorted()

    /**
     * The dictionary language of a layout name ("hi_latn_qwerty" is "hi-latn", "de_qwertz" is "de"; Croatian, Bosnian and
     * Serbian in Latin letters type with the Serbo-Croatian "sh", as in the app's KdicDictionaries.languageOf).
     */
    fun languageOf(name: String): String = when {
        name.startsWith("hi_latn") -> "hi-latn"
        name.startsWith("sr_latn") -> "sh"
        else -> name.substringBefore('_').let { if (it == "hr" || it == "bs") "sh" else it }
    }

    /** True for the InScript layouts, whose keys include the vowel signs ([SwipeKeyFolds.isIndicLayout]). */
    fun isIndic(name: String): Boolean = tokens(name)?.let { t -> SwipeKeyFolds.isIndicLayout(t.map { keyText(it) }) } == true

    private fun tokens(name: String): List<String>? {
        val f = File(dir, "$name.layout")
        if (!f.isFile) return null
        return f.readLines().dropWhile { it.trim() != "---" }.drop(1).filter { it.isNotBlank() && !it.startsWith("#") }.take(3)
            .flatMap { it.trim().split(Regex("\\s+")) }
    }

    private fun keyText(tok: String) = tok.substringBefore('[').substringBefore('*').substringBefore('^')

    /** A key token's shifted text and long-press characters (`ब^भ[६]`: भ, ६; `र^{ড়}`: ড়; `স^শ[ষ]`: শ, ষ). */
    fun alternates(tok: String): List<String> {
        val out = ArrayList<String>()
        val shifted = tok.substringAfter('^', "").substringBefore('[').substringBefore('*')
        if (shifted.isNotEmpty()) out += shifted.removePrefix("{").removeSuffix("}")
        if ('[' in tok) {
            val pop = tok.substringAfter('[').substringBeforeLast(']')
            var i = 0
            while (i < pop.length) {
                if (pop[i] == '{') {
                    val e = pop.indexOf('}', i).let { if (it < 0) pop.length else it }
                    out += pop.substring(i + 1, e)
                    i = e + 1
                } else {
                    val cp = pop.codePointAt(i)
                    out += String(Character.toChars(cp))
                    i += Character.charCount(cp)
                }
            }
        }
        return out
    }

    /**
     * The layout's letter keys. [indicKeys] ("Swipe through every key"): on an InScript layout its vowel signs, virama and
     * anusvara are keys too, and the characters of its keys' shift and long press fold onto them ([SwipeKeyFolds]); every
     * other layout is the same either way.
     */
    fun load(name: String, w: Float = 1080f, h: Float = 480f, indicKeys: Boolean = false): SwipeLayout? {
        val f = File(dir, "$name.layout")
        if (!f.isFile) return null
        val rows = f.readLines().dropWhile { it.trim() != "---" }.drop(1).filter { it.isNotBlank() && !it.startsWith("#") }
        val indic = indicKeys && isIndic(name)
        val keyTexts = ArrayList<String>()
        val alts = ArrayList<List<String>>()
        val letters = ArrayList<Char>()
        val l = ArrayList<Float>(); val t = ArrayList<Float>(); val r = ArrayList<Float>(); val b = ArrayList<Float>()
        val letterRows = rows.take(3)
        if (letterRows.isEmpty()) return null
        val rowH = h / letterRows.size
        for ((ri, row) in letterRows.withIndex()) {
            val toks = row.trim().split(Regex("\\s+"))
            val ws = toks.map { tok ->
                if (tok.startsWith("{gap")) tok.substringAfter(":", "0.5").substringBefore("}").toFloatOrNull() ?: 0.5f
                else tok.lastIndexOf('*').let { star -> if (star > 0) tok.substring(star + 1).toFloatOrNull() ?: 1f else 1f }
            }
            val total = ws.sum()
            var x = 0f
            for ((k, tok) in toks.withIndex()) {
                val kw = ws[k] / total * w
                val base = tok.substringBefore('[').substringBefore('*').substringBefore('^')
                if (SwipeKeyFolds.isSwipeKey(base, indic)) {
                    letters += base[0].lowercaseChar(); l += x; r += x + kw; t += ri * rowH; b += (ri + 1) * rowH
                    keyTexts += base
                    alts += alternates(tok)
                }
                x += kw
            }
        }
        if (letters.size < 10) return null
        val folds = if (indic) SwipeKeyFolds.folds(keyTexts, alts) else emptyMap()
        return SwipeLayout.fromKeyRects(letters.toCharArray(), l.toFloatArray(), t.toFloatArray(), r.toFloatArray(), b.toFloatArray(), folds)
    }
}
