package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LayoutSource
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The built-in layouts with the user's own: with none, exactly the built-in ones (off is exact); a custom layout keeps its
 * base's language and draws its own keys; one that cannot be used (deleted, locked, damaged) reads as its base layout; the store
 * numbers, limits and deletes them.
 */
class UserLayoutSourceTest {
    private val assetsDir = File("src/main/assets/layouts")
    private val assets = object : LayoutSource {
        override fun ids() = assetsDir.listFiles { f -> f.name.endsWith(".layout") }!!.map { it.name.removeSuffix(".layout") }.sorted()
        override fun read(id: String): String? = File(assetsDir, "$id.layout").takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }
    private val builtIn = LayoutRepository(assets)
    private val tmp: File = Files.createTempDirectory("kaon-layouts").toFile()
    private val storeDir = File(tmp, "layouts")
    private val store = CustomLayoutStore(storeDir)

    @AfterTest
    fun cleanUp() {
        tmp.deleteRecursively()
    }

    private fun copy(id: String, name: String = "Mine") = LayoutDraft.copyOf(id, assets.read(id)!!, name)

    /** English with q replaced by ŋ, a wider ŋ and an ø at the end of the top row. */
    private fun myEnglish(): LayoutDraft {
        val d = copy("en_qwerty", "English (Custom)")
        return d.withKey(0, 0, DraftKey.character("ŋ", listOf("ñ"), width = 1.5f)).insertKey(0, 10, DraftKey.character("ø"))
    }

    // ---- off is exact ----

    @Test
    fun withNoCustomLayoutTheLayoutsAreExactlyTheBuiltInOnes() {
        for (source in listOf(UserLayoutSource(assets, null), UserLayoutSource(assets, store))) {
            assertEquals(assets.ids(), source.ids())
            for (id in assets.ids()) assertEquals(assets.read(id), source.read(id), id)
            assertNull(source.read("xx_nothing"))
            val repo = LayoutRepository(source)
            assertEquals(builtIn.languageIds, repo.languageIds)
            assertEquals(builtIn.languages(), repo.languages())
            for (id in builtIn.languageIds) for (variant in FieldVariant.entries) for (numbers in listOf(false, true)) {
                assertSame(builtIn.resolve(id, LayerKind.LETTERS, variant, numbers), repo.resolve(id, LayerKind.LETTERS, variant, numbers), "$id $variant $numbers")
            }
        }
        assertFalse(storeDir.exists(), "nothing is made on the phone until the user saves a layout")
    }

    // ---- a custom layout ----

    @Test
    fun aSavedLayoutIsOfferedWithItsOwnKeysAndItsBasesLanguage() {
        val id = store.save(myEnglish())!!
        assertEquals("en_qwerty_custom1", id)
        val repo = LayoutRepository(UserLayoutSource(assets, store))
        assertTrue(id in repo.languageIds)
        assertTrue(repo.languages().contains(id to "English (Custom)"))
        val l = repo.get(id)
        val en = builtIn.get("en_qwerty")
        assertEquals(en.locale, l.locale)
        assertEquals(en.script, l.script)
        assertEquals(en.digits, l.digits)
        assertEquals("ŋ", l.rows[0].keys[0].text)
        assertEquals(1.5f, l.rows[0].keys[0].weight)
        assertEquals(11, l.rows[0].keys.size)
        assertEquals(listOf("ŋ") + en.letters.drop(1).take(9) + "ø" + en.letters.drop(10), l.letters, "the letters swipe typing reads")
        // the keyboard's own transforms work on it as on any layout
        val numbers = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, numberRow = true)
        assertEquals(5, numbers.rows.size)
        val email = repo.resolve(id, LayerKind.LETTERS, FieldVariant.EMAIL, numberRow = false)
        assertTrue(email.keys.any { it.text == "@" })
    }

    @Test
    fun aLayoutThatCannotBeUsedReadsAsItsBase() {
        val id = store.save(myEnglish())!!
        val en = assets.read("en_qwerty")
        // before the first unlock: no store
        assertEquals(en, UserLayoutSource(assets, null).read(id))
        // deleted
        assertEquals(en, UserLayoutSource(assets, store).read("en_qwerty_custom7"))
        // damaged, not a layout, or a layout of another base under this id
        File(storeDir, "en_qwerty_custom2.layout").writeText("kaon-layout: 1\nname: x\nbase: en_qwerty\n---\n{text:boom}")
        File(storeDir, "en_qwerty_custom3.layout").writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        File(storeDir, "en_qwerty_custom4.layout").writeText(LayoutFile.write(copy("de_qwertz")))
        // reads, but breaks the rules (no space bar)
        val noSpace = myEnglish().let { d -> d.copy(rows = d.rows.map { r -> r.filter { it.kind != DraftKind.SPACE } }) }
        File(storeDir, "en_qwerty_custom5.layout").writeText(LayoutFile.write(noSpace))
        // too big
        File(storeDir, "en_qwerty_custom6.layout").writeText(LayoutFile.write(myEnglish()) + "#" + "x".repeat(LayoutLimits.MAX_FILE_BYTES))
        val source = UserLayoutSource(assets, store)
        for (n in 2..6) assertEquals(en, source.read("en_qwerty_custom$n"), "custom$n")
        val repo = LayoutRepository(source)
        for (n in 2..6) {
            val l = repo.get("en_qwerty_custom$n")
            assertEquals("en-US", l.locale)
            assertEquals(builtIn.get("en_qwerty").letters, l.letters, "custom$n types English QWERTY")
        }
        // and a custom id of a layout that does not exist is no layout at all
        assertNull(source.read("xx_qwerty_custom1"))
        // Settings lists the files that read, so that one breaking a rule can be opened and fixed; the keyboard offers only good ones
        assertEquals(listOf(id, "en_qwerty_custom5"), store.list().map { it.first }, "the list shows the layouts that read")
    }

    @Test
    fun anEditIsReadAfterTheRepositoryIsToldAndADeleteFallsBackToTheBase() {
        val id = store.save(myEnglish())!!
        val repo = LayoutRepository(UserLayoutSource(assets, store))
        assertEquals("ŋ", repo.get(id).keys[0].text)
        store.save(myEnglish().withKey(0, 0, DraftKey.character("þ")), id)
        assertEquals("ŋ", repo.get(id).keys[0].text, "cached until invalidated")
        repo.invalidate()
        assertEquals("þ", repo.get(id).keys[0].text)
        assertTrue(store.delete(id))
        repo.invalidate()
        assertEquals("q", repo.get(id).keys[0].text, "its base layout")
        assertFalse(id in repo.languageIds)
    }

    // ---- the store ----

    @Test
    fun theStoreNumbersLimitsAndTellsOfChanges() {
        val before = CustomLayoutStore.version
        var told = 0
        val l: () -> Unit = { told++ }
        CustomLayoutStore.listeners.add(l)
        try {
            assertEquals("en_qwerty_custom1", store.save(myEnglish()))
            assertEquals("en_qwerty_custom2", store.save(myEnglish()))
            assertEquals("de_qwertz_custom1", store.save(copy("de_qwertz")))
            assertEquals(3, told)
            assertEquals(before + 3, CustomLayoutStore.version)
            // an id must belong to the draft's base
            assertNull(store.save(copy("de_qwertz"), "en_qwerty_custom1"))
            assertNull(store.save(copy("de_qwertz"), "../evil"))
            for (i in 4..LayoutLimits.MAX_LAYOUTS) assertNotNull(store.save(copy("fr_azerty")), "layout $i")
            assertNull(store.save(copy("fr_azerty")), "at most ${LayoutLimits.MAX_LAYOUTS}")
            assertNotNull(store.save(myEnglish(), "en_qwerty_custom1"), "an edit is always saved")
            assertTrue(store.delete("en_qwerty_custom2"))
            // a deleted number is not given again: what the keyboard remembers of the old layout (the language last used in an
            // app, the touch model) cannot come back to a new one
            assertEquals("en_qwerty_custom3", store.save(myEnglish()), "a number not used before")
            assertTrue(store.delete("en_qwerty_custom3"))
            assertEquals("en_qwerty_custom4", store.save(myEnglish()))
            assertFalse("en_qwerty_custom2" in store.ids())
            assertFalse(store.delete("../en_qwerty"))
            assertEquals(LayoutLimits.MAX_LAYOUTS, store.ids().size)
            assertTrue(storeDir.listFiles()!!.none { it.name.endsWith(".tmp") })
        } finally {
            CustomLayoutStore.listeners.remove(l)
        }
    }

    // ---- helpers ----

    private fun assertSame(a: KeyboardLayout, b: KeyboardLayout, where: String) {
        assertEquals(a.id, b.id, where)
        assertEquals(a.name, b.name, where)
        assertEquals(a.locale, b.locale, where)
        assertEquals(a.letters, b.letters, where)
        assertEquals(a.rows.size, b.rows.size, where)
        for (r in a.rows.indices) {
            assertEquals(a.rows[r].keys.map { Triple(it.type, it.text, it.weight) }, b.rows[r].keys.map { Triple(it.type, it.text, it.weight) }, where)
            assertEquals(a.rows[r].keys.map { it.popups to it.hint }, b.rows[r].keys.map { it.popups to it.hint }, where)
        }
        assertEquals(a.keys.count { it.type == KeyType.LETTER }, b.keys.count { it.type == KeyType.LETTER })
    }
}
