package io.github.namanwtf.kaon.keyboard.custom

import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.Transliteration
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayoutParser
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LayoutSource
import io.github.namanwtf.kaon.keyboard.emoji.EmojiRepository
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The model of the user's own layouts: ids, the key syntax, the drafts and their edits, the rules. Reads the shipped layouts. */
class CustomLayoutModelTest {
    private val dir = File("src/main/assets/layouts")
    private val assets = object : LayoutSource {
        override fun ids() = dir.listFiles { f -> f.name.endsWith(".layout") }!!.map { it.name.removeSuffix(".layout") }.sorted()
        override fun read(id: String): String? = File(dir, "$id.layout").takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }
    private val repo = LayoutRepository(assets)
    private val languages = repo.languageIds

    private fun copy(id: String, name: String = "Mine") = LayoutDraft.copyOf(id, assets.read(id)!!, name)

    // ---- ids ----

    @Test
    fun noBuiltInLayoutLooksLikeACustomOneAndEachIsItsOwnBase() {
        assertTrue(languages.size >= 60, "the shipped layouts were not found: $languages")
        for (id in assets.ids()) {
            assertFalse(CustomLayoutIds.isCustom(id), id)
            assertEquals(id, CustomLayoutIds.baseOf(id), "a built-in id is its own base: nothing changes without custom layouts")
        }
    }

    @Test
    fun aCustomIdNamesItsBaseAndKeepsItsLanguage() {
        for (base in languages) {
            val id = CustomLayoutIds.make(base, 1)
            assertTrue(CustomLayoutIds.isCustom(id), id)
            assertEquals(base, CustomLayoutIds.baseOf(id))
            assertEquals(KdicDictionaries.languageOf(base), KdicDictionaries.languageOf(id), "dictionary of $id")
            assertEquals(Transliteration.isLayout(base), Transliteration.isLayout(id), "transliteration of $id")
            assertEquals(Transliteration.language(base), Transliteration.language(id))
            assertEquals(EmojiRepository.namesLanguageOf(base), EmojiRepository.namesLanguageOf(id), "emoji names of $id")
            assertEquals(AddedLayouts.isAdded(base), AddedLayouts.isAdded(id))
        }
        assertEquals("hi-latn", KdicDictionaries.languageOf("hi_latn_qwerty_custom3"), "Hinglish stays Hinglish")
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift("bn_inscript_custom1", AutoShift.ONCE), "no automatic capital on InScript, custom or not")
        assertEquals(AutoShift.ONCE, AddedLayouts.autoShift("en_qwerty_custom1", AutoShift.ONCE))
    }

    @Test
    fun malformedIdsAreNotCustom() {
        for (id in listOf("", "en", "_custom1", "en_custom1x", "en_qwerty_custom0", "en_qwerty_custom100", "en_qwerty_custom", "EN_qwerty_custom1",
            "en_qwerty_custom1_custom2", "en qwerty_custom1", "../en_qwerty_custom1", "en_qwerty_custom01")) {
            assertFalse(CustomLayoutIds.isCustom(id), "'$id'")
        }
        assertFailsWith<IllegalArgumentException> { CustomLayoutIds.make("en_qwerty", 0) }
        assertFailsWith<IllegalArgumentException> { CustomLayoutIds.make("../x", 1) }
    }

    @Test
    fun theNextIdIsTheFirstFreeNumber() {
        assertEquals("en_qwerty_custom1", CustomLayoutIds.next("en_qwerty", emptyList()))
        assertEquals("en_qwerty_custom2", CustomLayoutIds.next("en_qwerty", listOf("en_qwerty_custom1", "de_qwertz_custom2")))
        assertNull(CustomLayoutIds.next("en_qwerty", (1..99).map { "en_qwerty_custom$it" }))
    }

    @Test
    fun deletingALayoutInUsePutsItsBaseInItsPlace() {
        val c = "de_qwertz_custom1"
        assertEquals(listOf("en_qwerty", "de_qwertz") to "de_qwertz", CustomLayoutIds.afterDelete(listOf("en_qwerty", c), c, c))
        // the base in use already: the custom one simply goes, and the open language is the base
        assertEquals(listOf("de_qwertz", "en_qwerty") to "de_qwertz", CustomLayoutIds.afterDelete(listOf("de_qwertz", c, "en_qwerty"), c, c))
        // the only layout: never an empty list
        assertEquals(listOf("de_qwertz") to "de_qwertz", CustomLayoutIds.afterDelete(listOf(c), c, c))
        // not in use: nothing changes
        assertEquals(listOf("en_qwerty") to "en_qwerty", CustomLayoutIds.afterDelete(listOf("en_qwerty"), "en_qwerty", c))
    }

    // ---- the key syntax ----

    @Test
    fun aCopyOfEveryLanguageLayoutIsExactlyThatLayout() {
        for (id in languages) {
            val base = repo.get(id)
            val draft = copy(id, base.name)
            val again = CustomLayoutCompiler.parse(id, draft, base)
            assertNotNull(again, "the copy of $id does not parse")
            assertSameKeys(base, again, id)
            assertEquals(base.letters, again.letters, "$id: the letters swipe typing is built on")
            assertEquals(base.locale, again.locale)
            assertEquals(base.script, again.script)
            assertEquals(base.rtl, again.rtl)
            assertEquals(base.digits, again.digits)
            assertEquals(base.lettersLabel, again.lettersLabel)
            // and the draft reads back from its own rows
            assertEquals(draft, LayoutDraft.parseRows(draft.name, id, draft.rowsText()), id)
        }
    }

    @Test
    fun everyShippedLanguageLayoutPassesTheRules() {
        for (id in languages) assertEquals(emptyList(), LayoutRules.validate(copy(id), repo.get(id)), id)
    }

    @Test
    fun tokensThatNeedEscapingRoundTrip() {
        val keys = listOf(
            DraftKey.character("{"), DraftKey.character("["), DraftKey.character("]"), DraftKey.character("*"), DraftKey.character("^"),
            DraftKey.character("\\"), DraftKey.character("#"), DraftKey.character("}"),
            DraftKey.character("a", listOf("[", "]", "{", "}", "\\", ".com", "x}y", "*", "#")),
            DraftKey.character("क", shifted = "क्ष"), DraftKey.character("क", shifted = "{"), DraftKey.character("ि"),
            DraftKey.character("य़"), DraftKey.character("é", width = 1.25f),
            DraftKey(DraftKind.COMMA, "،", popups = listOf("؛", "?")), DraftKey(DraftKind.PERIOD, "}"), DraftKey(DraftKind.GAP, width = 0.3f),
            DraftKey(DraftKind.SPACE, width = 5f), DraftKey(DraftKind.SYMBOLS), DraftKey(DraftKind.LANGUAGE), DraftKey(DraftKind.SHIFT, width = 2f),
        )
        for (k in keys) {
            val token = DraftTokens.format(k)
            assertEquals(1, DraftTokens.tokenize(token).size, "one token: $token")
            assertEquals(k, DraftTokens.parse(token), "round trip of $token")
        }
        // and LayoutParser reads them the same way
        val row = keys.filter { it.kind == DraftKind.CHARACTER }.distinctBy { it.main }.joinToString(" ") { DraftTokens.format(it) }
        val parsed = LayoutParser.parse("t", "name: T\nlocale: en\n---\n$row")
        assertEquals(keys.filter { it.kind == DraftKind.CHARACTER }.distinctBy { it.main }.map { it.main }, parsed.keys.map { it.text })
    }

    @Test
    fun keysACustomLayoutCannotHaveAreRefused() {
        for (t in listOf("{text:.com}", "{layer:symbols2}", "{layer:letters}", "{mic}", "{emoji}", "[a]", "a^", "a[b", "{shift:x}", "{comma:}",
            "a*0", "a*-1", "a*x", "{gap:0}", "{space}[x]", "{shift}^A", "a^b^c", "a[b][c]", "\\")) {
            assertFailsWith<DraftFormatException>("'$t'") { DraftTokens.parse(t) }
        }
    }

    // ---- edits ----

    @Test
    fun editsChangeOnlyWhatTheySay() {
        val d = copy("en_qwerty")
        val q = d.rows[0][0]
        assertEquals("q", q.main)
        val changed = d.withKey(0, 0, q.copy(main = "ŋ", popups = listOf("ñ")))
        assertEquals("ŋ", changed.rows[0][0].main)
        assertEquals(d.rows.drop(1), changed.rows.drop(1))
        val added = d.insertKey(0, 10, DraftKey.character("ø"))
        assertEquals(11, added.rows[0].size)
        assertEquals("ø", added.rows[0][10].main)
        assertEquals(d, added.removeKey(0, 10))
        val moved = d.moveKey(0, 0, 1)
        assertEquals(listOf("w", "q"), moved.rows[0].take(2).map { it.main })
        assertEquals(d, d.moveKey(0, 0, -1), "clamped at the row's start")
        // the special keys stay
        val shiftAt = d.rows[2].indexOfFirst { it.kind == DraftKind.SHIFT }
        assertEquals(d, d.removeKey(2, shiftAt))
        assertEquals(d, d.removeRow(3), "the row of the space bar stays")
        assertEquals("Renamed", d.renamed("Renamed").name)
    }

    @Test
    fun theNumberRowComesAndGoesAndTakesTheDigitsOffTheLongPress() {
        val en = repo.get("en_qwerty")
        val d = copy("en_qwerty")
        assertFalse(d.hasNumberRow(en.digits))
        val with = d.withNumberRow(en.digits)
        assertTrue(with.hasNumberRow(en.digits))
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), with.rows[0].map { it.main })
        assertEquals(listOf("é", "è", "ê", "ë", "ē"), with.rows[1][2].popups, "e keeps its accents, the 3 is on the number row")
        assertEquals(with, with.withNumberRow(en.digits), "never two")
        val without = with.withoutNumberRow(en.digits)
        assertFalse(without.hasNumberRow(en.digits))
        assertEquals(d.rows.size, without.rows.size)
        assertEquals(emptyList(), LayoutRules.validate(with, en))
        // the keyboard's own number row setting does not add a second one
        val layout = CustomLayoutCompiler.compile("en_qwerty_custom1", with, en)!!
        val shown = io.github.namanwtf.kaon.keyboard.LayoutTransforms.withNumberRow(layout)
        assertEquals(layout.rows.size, shown.rows.size)
        // Arabic digits for a layout that has them
        val ar = repo.get("ar_standard")
        val arWith = copy("ar_standard").withNumberRow(ar.digits)
        assertEquals(LayoutDraft.digitList(ar.digits), arWith.rows[0].map { it.main })
    }

    // ---- the rules ----

    private fun problems(d: LayoutDraft, base: KeyboardLayout? = repo.get(d.base)) = LayoutRules.validate(d, base).map { it.kind }.toSet()

    @Test
    fun eachRuleRefusesWhatItShould() {
        val d = copy("en_qwerty")
        assertTrue(LayoutProblem.Kind.UNKNOWN_BASE in problems(d, null))
        assertTrue(LayoutProblem.Kind.UNKNOWN_BASE in problems(d, repo.get("symbols1")))
        assertTrue(LayoutProblem.Kind.UNKNOWN_BASE in problems(d, repo.get("de_qwertz")), "a base other than the draft's")
        assertTrue(LayoutProblem.Kind.NAME_EMPTY in problems(d.renamed("  ")))
        assertTrue(LayoutProblem.Kind.NAME_TOO_LONG in problems(d.renamed("x".repeat(LayoutLimits.MAX_NAME_LENGTH + 1))))
        assertFalse(LayoutProblem.Kind.NAME_TOO_LONG in problems(d.renamed("x".repeat(LayoutLimits.MAX_NAME_LENGTH))))
        assertTrue(LayoutProblem.Kind.NAME_CHARACTERS in problems(d.renamed("a\u0007b")))
        assertTrue(LayoutProblem.Kind.NO_ROWS in problems(d.copy(rows = emptyList())))
        val sevenRows = d.copy(rows = d.rows + List(3) { listOf(DraftKey.character("ж")) })
        assertTrue(LayoutProblem.Kind.TOO_MANY_ROWS in problems(sevenRows))
        assertTrue(LayoutProblem.Kind.EMPTY_ROW in problems(d.copy(rows = listOf(listOf(DraftKey(DraftKind.GAP))) + d.rows)))
        val long = d.rows[0] + "áàâäãåāæçðéèêë".map { DraftKey.character(it.toString(), width = 0.5f) }
        assertTrue(LayoutProblem.Kind.TOO_MANY_KEYS_IN_ROW in problems(d.copy(rows = listOf(long) + d.rows.drop(1))))
        val many = d.copy(rows = List(6) { r -> List(14) { c -> DraftKey.character(String(Character.toChars(0x410 + r * 14 + c)), width = 0.5f) } } )
        assertTrue(LayoutProblem.Kind.TOO_MANY_KEYS in problems(many))
        val wide = d.withKey(0, 0, d.rows[0][0].copy(width = 3f)).withKey(0, 1, d.rows[0][1].copy(width = 3f)).withKey(0, 2, d.rows[0][2].copy(width = 3f)).withKey(0, 3, d.rows[0][3].copy(width = 3f))
        assertTrue(LayoutProblem.Kind.ROW_TOO_WIDE in problems(wide))
        assertTrue(LayoutProblem.Kind.WIDTH in problems(d.withKey(0, 0, d.rows[0][0].copy(width = 0.2f))))
        assertTrue(LayoutProblem.Kind.WIDTH in problems(d.withKey(0, 0, d.rows[0][0].copy(width = 3.5f))))
        assertTrue(LayoutProblem.Kind.EMPTY_KEY in problems(d.withKey(0, 0, DraftKey.character(""))))
        assertTrue(LayoutProblem.Kind.CHARACTER in problems(d.withKey(0, 0, DraftKey.character("ab"))))
        assertTrue(LayoutProblem.Kind.CHARACTER in problems(d.withKey(0, 0, DraftKey.character("\u0001"))))
        assertTrue(LayoutProblem.Kind.CHARACTER in problems(d.withKey(0, 0, DraftKey.character("\uE000"))), "private use")
        assertTrue(LayoutProblem.Kind.CHARACTER in problems(d.withKey(0, 0, DraftKey.character("\u202E"))), "a direction override")
        assertTrue(LayoutProblem.Kind.SHIFTED in problems(d.withKey(0, 0, DraftKey.character("q", shifted = "abcdefghi"))))
        assertTrue(LayoutProblem.Kind.POPUP_COUNT in problems(d.withKey(0, 0, DraftKey.character("q", List(25) { "x" }))))
        assertTrue(LayoutProblem.Kind.POPUP in problems(d.withKey(0, 0, DraftKey.character("q", listOf("123456789")))))
        assertTrue(LayoutProblem.Kind.POPUP in problems(d.withKey(0, 0, DraftKey.character("q", listOf("\u200B")))))
        val noSpace = d.copy(rows = d.rows.map { r -> r.filter { it.kind != DraftKind.SPACE } })
        assertEquals(setOf(LayoutProblem(LayoutProblem.Kind.MISSING_KEY, what = DraftKind.SPACE)), LayoutRules.validate(noSpace, repo.get("en_qwerty")).toSet())
        val twoEnters = d.insertKey(0, 0, DraftKey(DraftKind.ENTER))
        assertTrue(LayoutProblem.Kind.DUPLICATE_KEY in problems(twoEnters))
        assertTrue(LayoutProblem.Kind.DUPLICATE_LETTER in problems(d.insertKey(0, 0, DraftKey.character("Q"))), "q twice (any case)")
        val noLetters = d.copy(rows = d.rows.map { r -> r.map { if (it.kind == DraftKind.CHARACTER) it.copy(main = "1") else it } })
        assertTrue(LayoutProblem.Kind.NO_LETTERS in problems(noLetters))
        // joiners are allowed (the Indian scripts use them)
        assertFalse(LayoutProblem.Kind.POPUP in problems(d.withKey(0, 0, DraftKey.character("q", listOf("\u200D", "\u200C")))))
    }

    // ---- assertion helpers ----

    private fun assertSameKeys(a: KeyboardLayout, b: KeyboardLayout, id: String) {
        assertEquals(a.rows.size, b.rows.size, "$id rows")
        for (r in a.rows.indices) {
            val x = a.rows[r].keys
            val y = b.rows[r].keys
            assertEquals(x.size, y.size, "$id row $r")
            for (i in x.indices) {
                val p = x[i]
                val q = y[i]
                val where = "$id row $r key $i"
                assertEquals(p.type, q.type, where)
                assertEquals(p.label, q.label, where)
                assertEquals(p.text, q.text, where)
                assertEquals(p.shiftedLabel, q.shiftedLabel, where)
                assertEquals(p.shiftedText, q.shiftedText, where)
                assertEquals(p.popups, q.popups, where)
                assertEquals(p.shiftedPopups, q.shiftedPopups, where)
                assertEquals(p.weight, q.weight, where)
                assertEquals(p.target, q.target, where)
                assertEquals(p.hint, q.hint, where)
            }
        }
        assertEquals(a.keys.count { it.type == KeyType.LETTER }, b.keys.count { it.type == KeyType.LETTER })
    }
}
