package io.github.namanwtf.kaon.translate

import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

class ModelCatalogTest {
    private val catalog = ModelCatalog.BUILT_IN

    @Test
    fun theBuiltInCatalogHasEnglishWithFortyEightLanguagesBothWays() {
        // the eleven of translate-models-1 first, in their order, then those translate-models-2 added
        assertEquals(listOf("hi", "es", "fr", "de", "pt", "it", "ru", "ar", "bn", "ta", "te"), catalog.languages.take(11).map { it.code })
        assertEquals(
            listOf(
                "ja", "ko", "zh", "zh_hant", "tr", "nl", "pl", "id", "vi", "uk", "fa", "ur", "mr", "gu", "th",
                "kn", "ml", "ms", "tl", "ro", "hu", "el", "cs", "sv", "he",
                "bg", "ca", "da", "eu", "fi", "gl", "is", "lt", "lv", "nb", "sk", "sl",
            ),
            catalog.languages.drop(11).map { it.code },
        )
        assertEquals("en", catalog.codes.first())
        val one = setOf(FileKind.MODEL, FileKind.VOCAB, FileKind.LEX)
        val two = setOf(FileKind.MODEL, FileKind.SRC_VOCAB, FileKind.TRG_VOCAB, FileKind.LEX)
        for (lang in catalog.languages) {
            assertEquals(Direction("en", lang.code), lang.toLanguage.direction)
            assertEquals(Direction(lang.code, "en"), lang.toEnglish.direction)
            for (m in lang.directions) assertTrue(m.files.map { it.kind }.toSet().let { it == one || it == two }, "$m")
        }
        // Mozilla's English to Chinese, Japanese and Korean models read English with one vocabulary and write with another
        for (d in listOf("en-ja", "en-ko", "en-zh", "en-zh_hant", "zh_hant-en")) {
            val m = assertNotNull(catalog.model(Direction.parse(d)!!), d)
            assertEquals("srcvocab.${m.direction.from}${m.direction.to}.spm", m.sourceVocab.localName)
            assertEquals("trgvocab.${m.direction.from}${m.direction.to}.spm", m.targetVocab.localName)
        }
        val hi = catalog.model(Direction("en", "hi"))!!
        assertEquals(hi.sourceVocab, hi.targetVocab)
    }

    @Test
    fun theFilesOfTheFirstReleaseMayComeFromThereAndNoNewOne() {
        val first = catalog.languages.take(11).flatMap { it.directions }.flatMap { it.files }
        val added = catalog.languages.drop(11).flatMap { it.directions }.flatMap { it.files }
        assertEquals(66, first.size)
        for (f in first) assertEquals(ModelCatalog.FIRST_RELEASE, catalog.fallbackFor(f), f.name)
        for (f in added) assertEquals(null, catalog.fallbackFor(f), f.name)
        // a fallback line names a direction: all its files; never the catalog's own release, never a direction it lacks
        val pin = "a".repeat(64)
        val tsv = "release\ttranslate-models-2\n" +
            "en-hi\ttiny\tmodel\tm.gz\t$pin\t5\t5\nen-hi\ttiny\tvocab\tv.gz\t$pin\t5\t5\nen-hi\ttiny\tlex\tl.gz\t$pin\t5\t5\n" +
            "hi-en\ttiny\tmodel\tm2.gz\t$pin\t5\t5\nhi-en\ttiny\tvocab\tv2.gz\t$pin\t5\t5\nhi-en\ttiny\tlex\tl2.gz\t$pin\t5\t5\n" +
            "fallback\ttranslate-models-1\ten-hi\n"
        val c = ModelCatalog.parse(ByteArrayInputStream(tsv.toByteArray()))
        val m = c.model(Direction("en", "hi"))!!
        for (f in m.files) assertEquals("translate-models-1", c.fallbackFor(f))
        for (f in c.model(Direction("hi", "en"))!!.files) assertEquals(null, c.fallbackFor(f))
        assertEquals(m.file(FileKind.VOCAB), c.file("v.gz"))
        val own = ModelCatalog.parse(ByteArrayInputStream((tsv + "fallback\ttranslate-models-2\thi-en\n").toByteArray()))
        assertEquals(null, own.fallbackFor(own.model(Direction("hi", "en"))!!.file(FileKind.MODEL)))
        for (bad in listOf("fallback\tx\ten-hi\n", "fallback\ttranslate-models-1\ten-ja\n", "fallback\ttranslate-models-1\ten-hi\n", "fallback\ttranslate-models-1\n")) {
            assertFailsWith<IllegalArgumentException>(bad) { ModelCatalog.parse(ByteArrayInputStream((tsv + bad).toByteArray())) }
        }
    }

    @Test
    fun aModelWithTwoVocabulariesGivesTheEngineEach() {
        val pin = "a".repeat(64)
        fun row(d: String, kind: String, name: String) = "$d\tbase-memory\t$kind\t$name.gz\t$pin\t5\t5\n"
        val tsv = "release\ttranslate-models-2\n" +
            row("en-ja", "model", "model.enja") + row("en-ja", "srcvocab", "srcvocab.enja.spm") + row("en-ja", "trgvocab", "trgvocab.enja.spm") +
            row("en-ja", "lex", "lex.enja") + row("ja-en", "model", "model.jaen") + row("ja-en", "vocab", "vocab.jaen.spm") + row("ja-en", "lex", "lex.jaen")
        val c = ModelCatalog.parse(ByteArrayInputStream(tsv.toByteArray()))
        val m = c.model(Direction("en", "ja"))!!
        assertEquals(4, m.files.size)
        val yaml = EngineConfig.yaml(java.io.File("/m"), java.io.File("/s"), java.io.File("/t"), java.io.File("/l"))
        assertTrue("vocabs:\n  - \"/s\"\n  - \"/t\"\n" in yaml, yaml)
        // one vocabulary with a source one, or a source one without a target one, is refused
        assertFailsWith<IllegalArgumentException> { ModelCatalog.parse(ByteArrayInputStream((tsv + row("en-ja", "vocab", "vocab.enja.spm")).toByteArray())) }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(ByteArrayInputStream(tsv.replace(row("en-ja", "trgvocab", "trgvocab.enja.spm"), "").toByteArray()))
        }
    }

    @Test
    fun everyFileIsPinnedNamedOnceAndOfAPlausibleSize() {
        val files = catalog.languages.flatMap { it.directions }.flatMap { it.files }
        assertEquals(files.size, files.map { it.name }.toSet().size, "a release file name is used twice")
        for (f in files) {
            assertTrue(Regex("[0-9a-f]{64}").matches(f.sha256), f.name)
            assertTrue(f.name.endsWith(".gz") && !f.localName.endsWith(".gz"), f.name)
            assertTrue(f.bytes in 1..(48L shl 20), "${f.name}: ${f.bytes}")
            assertTrue(f.unpackedBytes >= f.bytes && f.unpackedBytes <= (64L shl 20), "${f.name}: ${f.unpackedBytes}")
            // the shortlist, vocabulary and model of a direction name it in their file names (enhi for en-hi)
            assertTrue(f.name.contains(f.direction.from + f.direction.to), f.name)
        }
    }

    @Test
    fun hindiIsTheSmallModelAndAPairIsAFewTensOfMegabytes() {
        val hi = assertNotNull(catalog.language("hi"))
        assertEquals("tiny", hi.toLanguage.architecture)
        assertEquals("tiny", hi.toEnglish.architecture)
        assertTrue(hi.downloadBytes in (20L shl 20)..(40L shl 20), "${hi.downloadBytes}")
        for (lang in catalog.languages) assertTrue(lang.downloadBytes < (80L shl 20), "${lang.code}: ${lang.downloadBytes}")
    }

    @Test
    fun aMalformedCatalogIsRefused() {
        fun parse(s: String, release: String = "release\ttranslate-models-1\n") =
            ModelCatalog.parse(ByteArrayInputStream((release + s).toByteArray()))
        val pin = "a".repeat(64)
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\tm.gz\tnot-a-pin\t1\t1\n") }
        assertFailsWith<IllegalArgumentException> { parse("hi-es\ttiny\tmodel\tm.gz\t$pin\t1\t1\n") }
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\tm.gz\t$pin\t1\t1\n") } // vocab and lex missing
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\t../m.gz\t$pin\t1\t1\n") }
        // the source column of translate-models-1's catalog is gone from the app (tools/translate/sources.tsv)
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\tm.gz\t$pin\t1\t1\tmodels/en-hi/m.gz\n") }
        // a language with only one direction is not offered
        val one = parse(
            "en-hi\ttiny\tmodel\tm.gz\t$pin\t1\t1\nen-hi\ttiny\tvocab\tv.gz\t$pin\t1\t1\nen-hi\ttiny\tlex\tl.gz\t$pin\t1\t1\n",
        )
        assertTrue(one.languages.isEmpty())
        // the release the files are on: exactly one line, a tag of the models' kind
        assertEquals("translate-models-7", parse("", "release\ttranslate-models-7\n").release)
        assertFailsWith<IllegalArgumentException> { parse("", "") }
        assertFailsWith<IllegalArgumentException> { parse("", "release\ttranslate-models-1\nrelease\ttranslate-models-2\n") }
        assertFailsWith<IllegalArgumentException> { parse("", "release\tlanguage-packs-1\n") }
        assertFailsWith<IllegalArgumentException> { parse("", "release\ttranslate-models-1/../x\n") }
    }

    @Test
    fun theBuiltInCatalogNamesItsRelease() {
        assertEquals("translate-models-2", catalog.release)
    }

    @Test
    fun directionsParseOnlyTwoDifferentCodes() {
        assertEquals(Direction("en", "hi"), Direction.parse("en-hi"))
        assertEquals(null, Direction.parse("en-en"))
        assertEquals(null, Direction.parse("eng-hi"))
        assertEquals(null, Direction.parse("en_hi"))
        assertEquals(null, Direction.parse("en-HI"))
        assertEquals(null, Direction.parse("en-zh_x"))
        // Mozilla's code for Chinese in Traditional characters
        assertEquals(Direction("zh_hant", "en"), Direction.parse("zh_hant-en"))
    }
}
