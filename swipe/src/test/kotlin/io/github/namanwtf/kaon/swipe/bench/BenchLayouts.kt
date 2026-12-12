/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe.bench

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

    fun load(name: String, w: Float = 1080f, h: Float = 480f): SwipeLayout? {
        val f = File(dir, "$name.layout")
        if (!f.isFile) return null
        val rows = f.readLines().dropWhile { it.trim() != "---" }.drop(1).filter { it.isNotBlank() && !it.startsWith("#") }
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
                if (base.length == 1 && base[0].isLetter()) {
                    letters += base[0].lowercaseChar(); l += x; r += x + kw; t += ri * rowH; b += (ri + 1) * rowH
                }
                x += kw
            }
        }
        if (letters.size < 10) return null
        return SwipeLayout.fromKeyRects(letters.toCharArray(), l.toFloatArray(), t.toFloatArray(), r.toFloatArray(), b.toFloatArray())
    }
}
