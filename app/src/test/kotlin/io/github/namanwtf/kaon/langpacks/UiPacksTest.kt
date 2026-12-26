package io.github.namanwtf.kaon.langpacks

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Kaon in <language>" (docs/TRANSLATIONS.md): the table, the resources that answer from it with English for anything it
 * lacks, and the packs of the repository: each pinned by the catalog, listed for Android, and every text formatting with the
 * arguments its English text is given.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UiPacksTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() {
        UiPacks.folder(context).deleteRecursively()
        UiPacks.changed()
    }

    @After
    fun cleanUp() = clean()

    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "tools/i18n").isDirectory) dir = dir.parentFile
        return File(assertNotNull(dir, "the repository root"), path)
    }

    private fun packText(id: String): String =
        GZIPInputStream(repoFile("tools/i18n/packs/$id.kui.gz").inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8)

    /** Puts [text] on the phone as the pack [id], as a download does: the file and the note of the pin it was checked against. */
    private fun install(id: String, text: String = packText(id)) {
        val folder = UiPacks.folder(context).apply { mkdirs() }
        val file = assertNotNull(UiPacks.catalog(context).pack(id)).files.single()
        File(folder, file.localName).writeText(text)
        File(folder, file.localName + ".sha256").writeText(file.sha256)
        UiPacks.changed()
    }

    private fun inLanguage(tag: String): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })

    @Test
    fun aTableReadsItsEscapesAndPluralsAndLacksWhatItDoesNotHave() {
        val t = UiTable.read("kaon-ui\t1\tru\na\tx\\ny\\tz\\\\w\nb#one\tодин\nb#many\tмного\nb#other\tдругое\n", "ru")
        assertEquals("x\ny\tz\\w", t.text("a"))
        assertNull(t.text("missing"), "a text the table lacks is English")
        assertEquals("один", t.plural("b", 1))
        assertEquals("один", t.plural("b", 21), "Russian's 'one' is also 21")
        assertEquals("много", t.plural("b", 5))
        assertNull(t.plural("c", 1))
        assertEquals(false, t.rtl)
        assertTrue(UiTable.read("kaon-ui\t1\tar\n", "ar").rtl, "Arabic is mirrored")
        assertTrue(UiTable.read("kaon-ui\t1\the\n", "he").rtl)
        assertFailsWith<IllegalArgumentException> { UiTable.read("kaon-ui\t1\tde\n", "es") }
        assertFailsWith<IllegalArgumentException> { UiTable.read("kaon-ui\t1\tes\nno tab here\n", "es") }
    }

    /** No translation on the phone: Android's own resources, untouched (Kaon exactly as in 0.1.37). */
    @Test
    fun withoutATranslationTheResourcesAreAndroidsOwn() {
        val base = context.resources
        assertSame(base, UiPacks.resources(context, base, null), "English")
        val es = inLanguage("es")
        assertSame(es.resources, UiPacks.resources(es, es.resources, null), "Spanish, nothing downloaded")
        assertNull(UiPacks.offerFor(context), "a phone in English is offered nothing")
    }

    @Test
    fun aDownloadedTranslationAnswersItsTextsAndEnglishTheRest() {
        install("es")
        val es = inLanguage("es-MX")
        val res = UiPacks.resources(es, es.resources, null)
        assertTrue(res is UiResources, "Spanish (Mexico) uses the Spanish translation")
        assertEquals("Escritura", res.getString(R.string.ui_nav_typing))
        assertEquals("3 en uso", res.getString(R.string.ui_nav_languages_summary, 3))
        assertEquals("1 resultado", res.getQuantityString(R.plurals.ui_search_count, 1, 1))
        assertEquals("2 resultados", res.getQuantityString(R.plurals.ui_search_count, 2, 2))
        assertEquals("Kaon", res.getString(R.string.app_name), "not translated: English")
        assertEquals("Deutsch", res.getString(R.string.subtype_de), "not translated: English")
        assertEquals(es.resources.getString(android.R.string.ok), res.getString(android.R.string.ok), "Android's own texts are Android's")
        assertEquals(es.resources.getBoolean(R.bool.kaon_inline_autofill), res.getBoolean(R.bool.kaon_inline_autofill), "only texts change")
        assertSame(res, UiPacks.resources(es, es.resources, res), "kept while nothing changed")
        // English, and a language without a translation, are Android's own even with Spanish on the phone
        assertSame(context.resources, UiPacks.resources(context, context.resources, res))
        val sw = inLanguage("sw")
        assertSame(sw.resources, UiPacks.resources(sw, sw.resources, null))
        // deleted: English again
        UiPacks.folder(context).deleteRecursively()
        UiPacks.changed()
        assertSame(es.resources, UiPacks.resources(es, es.resources, res))
    }

    @Test
    fun aDamagedTranslationIsEnglish() {
        val es = inLanguage("es")
        install("es", packText("es") + "extra\tline\n")
        assertSame(es.resources, UiPacks.resources(es, es.resources, null), "not the pinned size: never read")
        install("es", "kaon-ui\t1\tde\n" + packText("es").substringAfter('\n'))
        assertSame(es.resources, UiPacks.resources(es, es.resources, null), "a table of another language: never used")
        install("es")
        File(UiPacks.folder(context), "es.kui.sha256").delete()
        UiPacks.changed()
        assertSame(es.resources, UiPacks.resources(es, es.resources, null), "not checked against its pin: never read")
    }

    @Test
    fun theTranslationOfALanguageIsFoundByItsLocale() {
        val catalog = UiPacks.catalog(context)
        assertEquals("es", UiPacks.packOf(Locale.forLanguageTag("es-419"), catalog))
        assertNull(UiPacks.packOf(Locale.ENGLISH, catalog))
        assertNull(UiPacks.packOf(Locale.forLanguageTag("en-IN"), catalog))
        assertNull(UiPacks.packOf(Locale.forLanguageTag("zh-Hant-TW"), catalog), "Traditional Chinese is not Simplified")
        assertNull(UiPacks.packOf(Locale.forLanguageTag("zh-HK"), catalog))
        assertEquals("he", UiPacks.languageOf(Locale("iw")), "Java's old code for Hebrew")
        assertEquals("id", UiPacks.languageOf(Locale("in")), "and Indonesian")
        assertEquals("Español", UiPacks.nameOf("es"))
    }

    @Test
    @Config(qualifiers = "es")
    fun aPhoneInALanguageWithATranslationIsOfferedIt() {
        assertEquals("es", UiPacks.offerFor(context))
        install("es")
        assertNull(UiPacks.offerFor(context), "once it is on the phone, nothing is offered")
    }

    /** Each pack of the repository is the one the catalog pins, and Android 13+ offers each language. */
    @Test
    fun theCatalogPinsEveryPackAndAndroidListsEveryLanguage() {
        val catalog = UiPacks.catalog(context)
        assertTrue(catalog.packs.isNotEmpty())
        assertTrue(PackFlavor.UI.release.matches(catalog.release), catalog.release)
        val locales = repoFile("app/src/main/res/xml/locales_config.xml").readText()
        assertTrue("android:name=\"en\"" in locales)
        for (pack in catalog.packs) {
            val file = pack.files.single()
            assertEquals(PackFileKind.UI, file.kind)
            val bytes = repoFile(file.path).readBytes()
            assertEquals(file.sha256, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, file.name)
            assertEquals(file.bytes, bytes.size.toLong())
            val tag = pack.layouts.single()
            assertTrue("android:name=\"$tag\"" in locales, "$tag is offered in Android's settings")
            assertEquals(pack.id, UiPacks.languageOf(Locale.forLanguageTag(tag)))
        }
    }

    /**
     * Every translated text formats with the arguments Kaon gives its English text (a mismatch would crash a screen): the
     * checker (tools/i18n/translations.py) says so too, and here Java's own formatter agrees, for every language.
     */
    @Test
    fun everyTranslatedTextFormatsWithTheArgumentsOfItsEnglishText() {
        val res = context.resources
        val pattern = Regex("%(?:(\\d+)\\$)?[-#+0,(]*\\d*(?:\\.\\d+)?([bBhHsScCdoxXeEfgGaAn%])")
        for (pack in UiPacks.catalog(context).packs) {
            val table = UiTable.read(packText(pack.id), pack.id, pack.layouts.single())
            val lines = packText(pack.id).lines().drop(1).filter { it.isNotEmpty() }
            var checked = 0
            for (line in lines) {
                val key = line.substringBefore('\t')
                if (key.startsWith("offline:")) continue
                val name = key.substringBefore('#')
                val plural = '#' in key
                val id = res.getIdentifier(name, if (plural) "plurals" else "string", context.packageName)
                assertTrue(id != 0, "${pack.id}: $key is not a text of Kaon")
                val english = if (plural) res.getQuantityText(id, 5).toString() else res.getText(id).toString()
                val args = pattern.findAll(english).filter { it.groupValues[2] != "%" }
                    .map { m -> m.groupValues[1].ifEmpty { "0" }.toInt() to m.groupValues[2] }
                    .sortedBy { it.first }.map<Pair<Int, String>, Any> { (_, c) -> if (c == "d") 7 else "x" }.toList().toTypedArray()
                val text = if (plural) table.plural(name, 5) ?: continue else assertNotNull(table.text(name), key)
                // a text without arguments is never formatted (getString without them): a % there is a percent sign
                if (args.isEmpty()) continue
                String.format(table.locale, text, *args)
                checked++
            }
            assertTrue(checked > 100, "${pack.id}: only $checked texts with arguments")
        }
    }
}
