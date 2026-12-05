/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Shared fixtures for the swipe engine tests. */
object SwipeTestData {
    const val WORD_LIST = "en_wordfreq_50k.tsv"

    val qwertyLetters = "qwertyuiopasdfghjklzxcvbnm".toCharArray()

    fun resource(name: String): String =
        checkNotNull(SwipeTestData::class.java.getResourceAsStream("/swipe/$name")) { "missing test resource $name" }
            .bufferedReader().use { it.readText() }

    val golden: JsonObject by lazy { Json.parseToJsonElement(resource("ctc_golden.json")).jsonObject }

    fun JsonArray.doubles(): DoubleArray = DoubleArray(size) { this[it].jsonPrimitive.double }

    /** The golden fixture's layout, in its normalised frame (alphabetical column order). */
    val goldenLayout: SwipeLayout by lazy {
        val l = golden["layout"]!!.jsonObject
        val letters = l["letters"]!!.jsonPrimitive.content.toCharArray()
        val cx = l["cx"]!!.jsonArray.doubles()
        val cy = l["cy"]!!.jsonArray.doubles()
        SwipeLayout(letters, FloatArray(cx.size) { cx[it].toFloat() }, FloatArray(cy.size) { cy[it].toFloat() })
    }

    /** The English test word list: (word, frequency 0..255), most frequent first. */
    val enWords: List<Pair<String, Int>> by lazy {
        resource(WORD_LIST).lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> line.split('\t').let { it[0] to it[1].toInt() } }
            .toList()
    }

    /** English lexicon over a..z, built once for all tests. */
    val enLexicon: SwipeLexicon by lazy { SwipeLexiconBuilder.build(('a'..'z').toList().toCharArray(), enWords) }

    val modelBytes: ByteArray by lazy { checkNotNull(OnnxEmissionModel.bundledModelBytes()) { "bundled model missing" } }
}
