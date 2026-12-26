package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.prediction.KdlmModel
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.PredictionPackSource
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The catalog of the "Better suggestions" downloads (assets/predictionpacks.tsv, docs/PREDICTION_PACKS.md) against the models
 * it pins: every pin is the committed file, byte for byte, compressed and unpacked; every model reads and is of its language,
 * a language whose dictionary the APK carries; and the catalog is its own (its own tags, never the language packs').
 */
class PredictionPackCatalogTest {
    private val repo = File("..").canonicalFile
    private val catalog = File("src/main/assets/" + PackFlavor.PREDICTION.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.PREDICTION) }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test
    fun everyPinIsTheCommittedModelAndItReads() {
        assertTrue(catalog.packs.map { it.id }.containsAll(listOf("en", "de", "fr", "es", "it", "pt", "nl", "pl", "ru", "tr", "hi-latn")), catalog.packs.map { it.id }.toString())
        assertTrue(catalog.release.startsWith("prediction-packs-"), catalog.release)
        for (p in catalog.packs) {
            val f = p.files.single()
            assertEquals(PackFileKind.PREDICTION, f.kind)
            assertEquals(listOf(p.id), p.layouts)
            assertEquals("${p.id}.kdlm", f.localName)
            val gz = File(repo, f.path).readBytes()
            assertEquals(f.bytes, gz.size.toLong(), f.path)
            assertEquals(f.sha256, sha256(gz), f.path)
            val raw = GZIPInputStream(gz.inputStream()).use { it.readBytes() }
            assertEquals(f.unpackedBytes, raw.size.toLong(), f.path)
            assertEquals(f.unpackedSha256, sha256(raw), f.path)
            val model = KdlmModel.read(raw)
            assertEquals(p.id, model.language)
            assertTrue(File("src/main/assets/dicts/${p.id}.kdic").isFile, "${p.id}: no dictionary in the APK")
            // a model keeps the dictionary's words its text has: from about 10 400 (Hinglish) to the most a model holds
            assertTrue(model.wordCount > 10_000, "${p.id}: ${model.wordCount} words")
            // the words compared in place in the mapped file (no strings made) find themselves, in every language's letters
            for (i in 0 until model.wordCount step 61) assertEquals(i, model.id(model.wordAt(i)), "${p.id}: ${model.wordAt(i)}")
            val all = (0 until model.wordCount).map(model::wordAt)
            for (w in all.filterIndexed { i, _ -> i % 4999 == 0 }) {
                val prefix = KdlmModel.fold(w.take(2))
                val (lo, hi) = model.prefixRange(prefix)
                val want = all.indices.filter { i -> KdlmModel.fold(all[i]).startsWith(prefix) }
                assertEquals(want, (lo until hi).toList(), "${p.id}: $prefix")
            }
        }
    }

    @Test
    fun theCatalogsDoNotMix() {
        // the prediction catalog is no language-pack catalog, and the language packs' is no prediction catalog
        assertFailsWith<IllegalArgumentException> {
            File("src/main/assets/" + PackFlavor.PREDICTION.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.LANGUAGE) }
        }
        assertFailsWith<IllegalArgumentException> {
            File("src/main/assets/" + PackFlavor.LANGUAGE.asset).inputStream().use { LanguagePackCatalog.parse(it, PackFlavor.PREDICTION) }
        }
        // each source asks only its own releases
        assertFailsWith<IllegalArgumentException> { PredictionPackSource.url("language-packs-1", "en.kdlm.gz") }
        assertFailsWith<IllegalArgumentException> { LanguagePackSource.url(catalog.release, "en.kdlm.gz") }
        assertTrue(PredictionPackSource.url(catalog.release, "en.kdlm.gz").endsWith("/${catalog.release}/en.kdlm.gz"))
    }

    @Test
    fun aLineThatIsNotAModelIsRefused() {
        val pin = "0".repeat(64)
        fun parse(line: String) = LanguagePackCatalog.parse("release\tprediction-packs-1\n$line\n".byteInputStream(), PackFlavor.PREDICTION)
        parse("en\ten\tprediction\ten.kdlm.gz\t$pin\t10\t$pin\t20\ttools/dicts/predpacks/en.kdlm.gz")
        assertFailsWith<IllegalArgumentException> { parse("en\ten\tdictionary\ten.kdlm.gz\t$pin\t10\t$pin\t20\ttools/dicts/predpacks/en.kdlm.gz") }
        assertFailsWith<IllegalArgumentException> { parse("en\ten\tprediction\ten.kdlm.gz\t$pin\t10\t$pin\t20\tapp/src/main/assets/dicts/en.kdic") }
        assertFailsWith<IllegalArgumentException> { parse("en\ten\tprediction\tde.kdlm.gz\t$pin\t10\t$pin\t20\ttools/dicts/predpacks/en.kdlm.gz") }
    }
}
