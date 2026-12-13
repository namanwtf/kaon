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
    fun theBuiltInCatalogHasEnglishWithElevenLanguagesBothWays() {
        assertEquals(listOf("hi", "es", "fr", "de", "pt", "it", "ru", "ar", "bn", "ta", "te"), catalog.languages.map { it.code })
        assertEquals("en", catalog.codes.first())
        for (lang in catalog.languages) {
            assertEquals(Direction("en", lang.code), lang.toLanguage.direction)
            assertEquals(Direction(lang.code, "en"), lang.toEnglish.direction)
            for (m in lang.directions) assertEquals(FileKind.entries.toSet(), m.files.map { it.kind }.toSet(), "$m")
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
            // the record of where Mozilla publishes it
            assertTrue(f.source.startsWith("models/${f.direction.id}/") && f.source.endsWith("/" + f.name), f.source)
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
        for (lang in catalog.languages) assertTrue(lang.downloadBytes < (60L shl 20), "${lang.code}: ${lang.downloadBytes}")
    }

    @Test
    fun aMalformedCatalogIsRefused() {
        fun parse(s: String, release: String = "release\ttranslate-models-1\n") =
            ModelCatalog.parse(ByteArrayInputStream((release + s).toByteArray()))
        val pin = "a".repeat(64)
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\tm.gz\tnot-a-pin\t1\t1\tmodels/en-hi/m.gz\n") }
        assertFailsWith<IllegalArgumentException> { parse("hi-es\ttiny\tmodel\tm.gz\t$pin\t1\t1\tx\n") }
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\tm.gz\t$pin\t1\t1\tx\n") } // vocab and lex missing
        assertFailsWith<IllegalArgumentException> { parse("en-hi\ttiny\tmodel\t../m.gz\t$pin\t1\t1\tx\n") }
        // a language with only one direction is not offered
        val one = parse(
            "en-hi\ttiny\tmodel\tm.gz\t$pin\t1\t1\tx\nen-hi\ttiny\tvocab\tv.gz\t$pin\t1\t1\tx\nen-hi\ttiny\tlex\tl.gz\t$pin\t1\t1\tx\n",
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
        assertEquals(ModelCatalog.FIRST_RELEASE, catalog.release)
    }

    @Test
    fun directionsParseOnlyTwoDifferentCodes() {
        assertEquals(Direction("en", "hi"), Direction.parse("en-hi"))
        assertEquals(null, Direction.parse("en-en"))
        assertEquals(null, Direction.parse("eng-hi"))
        assertEquals(null, Direction.parse("en_hi"))
    }
}
