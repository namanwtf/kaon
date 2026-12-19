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
            "a*0", "a*-1", "a*x", "{gap:0}", "{space}[x]", "{shift}^A", "a^b^c", "a[b][c]", "\\",
            // widths are plain decimals only
            "a*1.5f", "a*0x1p0", "a*1e1", "a*NaN", "a*Infinity", "a*1.", "a*+1", "{gap:0.5d}", "{gap:1e0}")) {
            assertFailsWith<DraftFormatException>("'$t'") { DraftTokens.parse(t) }
        }
    }

    @Test
    fun plainDecimalWidthsAreRead() {
        assertEquals(1.5f, DraftTokens.parse("a*1.5").width)
        assertEquals(0.25f, DraftTokens.parse("a*.25").width)
        assertEquals(2f, DraftTokens.parse("a*2").width)
        assertEquals(0.1f, DraftTokens.parse("{gap:0.1}").width)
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
        val L = LayoutProblem.Kind.LAYOUT
        val N = LayoutProblem.Kind.NAME
        val R = LayoutProblem.Kind.ROW
        val K = LayoutProblem.Kind.KEY
        assertTrue(L in problems(d, null))
        assertTrue(L in problems(d, repo.get("symbols1")))
        assertTrue(L in problems(d, repo.get("de_qwertz")), "a base other than the draft's")
        assertTrue(N in problems(d.renamed("  ")))
        assertTrue(N in problems(d.renamed("x".repeat(LayoutLimits.MAX_NAME_LENGTH + 1))))
        assertFalse(N in problems(d.renamed("x".repeat(LayoutLimits.MAX_NAME_LENGTH))))
        assertTrue(N in problems(d.renamed("a\u0007b")))
        assertTrue(L in problems(d.copy(rows = emptyList())))
        val sevenRows = d.copy(rows = d.rows + List(3) { listOf(DraftKey.character("ж")) })
        assertTrue(L in problems(sevenRows))
        assertTrue(R in problems(d.copy(rows = listOf(listOf(DraftKey(DraftKind.GAP))) + d.rows)))
        val long = d.rows[0] + "áàâäãåāæçðéèêë".map { DraftKey.character(it.toString(), width = 0.5f) }
        assertTrue(R in problems(d.copy(rows = listOf(long) + d.rows.drop(1))))
        val many = d.copy(rows = List(6) { r -> List(14) { c -> DraftKey.character(String(Character.toChars(0x410 + r * 14 + c)), width = 0.5f) } } )
        assertTrue(L in problems(many))
        val wide = d.withKey(0, 0, d.rows[0][0].copy(width = 3f)).withKey(0, 1, d.rows[0][1].copy(width = 3f)).withKey(0, 2, d.rows[0][2].copy(width = 3f)).withKey(0, 3, d.rows[0][3].copy(width = 3f))
        assertTrue(R in problems(wide))
        assertTrue(K in problems(d.withKey(0, 0, d.rows[0][0].copy(width = 0.2f))))
        assertTrue(K in problems(d.withKey(0, 0, d.rows[0][0].copy(width = 3.5f))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character(""))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("ab"))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("\u0001"))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("\uE000"))), "private use")
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("\u202E"))), "a direction override")
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", shifted = "abcdefghi"))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", List(25) { "x" }))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", listOf("123456789")))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", listOf("\u200B")))))
        val noSpace = d.copy(rows = d.rows.map { r -> r.filter { it.kind != DraftKind.SPACE } })
        assertEquals(setOf(LayoutProblem(LayoutProblem.Kind.SPECIAL, what = DraftKind.SPACE)), LayoutRules.validate(noSpace, repo.get("en_qwerty")).toSet())
        val twoEnters = d.insertKey(0, 0, DraftKey(DraftKind.ENTER))
        assertEquals(setOf(LayoutProblem(LayoutProblem.Kind.SPECIAL, what = DraftKind.ENTER)), LayoutRules.validate(twoEnters, repo.get("en_qwerty")).toSet())
        assertTrue(LayoutProblem.Kind.DUPLICATE in problems(d.insertKey(0, 0, DraftKey.character("Q"))), "q twice (any case)")
        val noLetters = d.copy(rows = d.rows.map { r -> r.map { if (it.kind == DraftKind.CHARACTER) it.copy(main = "1") else it } })
        assertTrue(L in problems(noLetters))
        // joiners are allowed (the Indian scripts use them)
        assertFalse(K in problems(d.withKey(0, 0, DraftKey.character("q", listOf("\u200D", "\u200C")))))
        // each problem once
        val broken = d.withKey(0, 0, DraftKey.character("", width = 9f, shifted = "\u0001"))
        assertEquals(1, LayoutRules.validate(broken, repo.get("en_qwerty")).count { it.kind == K })
    }

    @Test
    fun aKeyTypesOneCharacterWithAFewAccentsAtMost() {
        val d = copy("en_qwerty")
        val K = LayoutProblem.Kind.KEY
        assertFalse(K in problems(d.withKey(0, 0, DraftKey.character("a" + "\u0301".repeat(LayoutLimits.MAX_MARKS)))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("a" + "\u0301".repeat(LayoutLimits.MAX_MARKS + 1)))))
        assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("a" + "\u0301".repeat(1500)))), "no label piled over its neighbours")
        assertTrue(K in problems(d.withKey(0, 0, DraftKey(DraftKind.COMMA, "," + "\u0301".repeat(9)))))
    }

    @Test
    fun anAccentWrittenEitherWayIsTheSameLetter() {
        val d = copy("en_qwerty")
        val composed = d.insertKey(0, 0, DraftKey.character("\u00E9")).insertKey(1, 0, DraftKey.character("e\u0301"))
        assertTrue(LayoutProblem.Kind.DUPLICATE in problems(composed))
        assertTrue(LayoutProblem.Kind.DUPLICATE in problems(d.insertKey(0, 0, DraftKey.character("\u00C9")).insertKey(1, 0, DraftKey.character("e\u0301"))))
    }

    @Test
    fun charactersThatShowNothingAreRefused() {
        val d = copy("en_qwerty")
        val K = LayoutProblem.Kind.KEY
        for (cp in listOf(0x3164, 0x2800, 0x115F, 0x1160, 0xFFA0, 0x034F, 0x17B4, 0x180B, 0xFE0F, 0xE0100)) {
            val c = String(Character.toChars(cp))
            assertFalse(LayoutLimits.allowedCodePoint(cp), "U+%04X".format(cp))
            assertTrue(K in problems(d.withKey(0, 0, DraftKey.character(c))), "U+%04X as a key".format(cp))
            assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", listOf(c)))), "U+%04X on the long press".format(cp))
            assertTrue(K in problems(d.withKey(0, 0, DraftKey.character("q", shifted = "Q$c"))), "U+%04X shifted".format(cp))
        }
        assertTrue(LayoutProblem.Kind.NAME in problems(d.renamed("\u3164\u3164")))
    }

    @Test
    fun theRowOfTheSpaceBarIsTwoKeysWideAtLeast() {
        val d = copy("en_qwerty")
        val last = d.rows.lastIndex
        val narrow = d.copy(rows = d.rows.dropLast(1) + listOf(listOf(DraftKey(DraftKind.SPACE, width = 0.5f), DraftKey(DraftKind.ENTER, width = 0.5f))))
        // the other special keys moved up, so that only the width is wrong
        val moved = narrow.copy(rows = narrow.rows.mapIndexed { i, r -> if (i == 0) r + d.rows[last].filter { it.kind.isSpecial && it.kind != DraftKind.SPACE && it.kind != DraftKind.ENTER } else r })
        assertEquals(setOf(LayoutProblem(LayoutProblem.Kind.ROW, last)), LayoutRules.validate(moved, repo.get("en_qwerty")).filter { it.kind == LayoutProblem.Kind.ROW }.toSet())
        val ok = moved.copy(rows = moved.rows.dropLast(1) + listOf(listOf(DraftKey(DraftKind.SPACE, width = 1f), DraftKey(DraftKind.ENTER, width = 1f))))
        assertFalse(LayoutProblem.Kind.ROW in problems(ok))
    }

    // ---- assertion helpers ----

    // ---- the space bar and split mode ----

    @Test
    fun theSpaceBarShowsTheBaseLanguageAndTheOwnNameAsTheLayout() {
        val names = mapOf("en_qwerty" to "English (QWERTY)", "en_dvorak" to "English (Dvorak)")
        val alone = io.github.namanwtf.kaon.keyboard.SpaceBarText.ofNames("en_qwerty_custom1", "My keys", listOf("en_qwerty_custom1" to "My keys"), names::get)
        assertEquals("English", alone.language)
        assertEquals("", alone.variant)
        assertEquals("My keys", alone.layoutName)
        val two = io.github.namanwtf.kaon.keyboard.SpaceBarText.ofNames(
            "en_qwerty_custom1", "My keys", listOf("en_qwerty_custom1" to "My keys", "en_dvorak" to "English (Dvorak)"), names::get,
        )
        assertEquals("English", two.language)
        assertEquals("My keys", two.variant)
        val dvorak = io.github.namanwtf.kaon.keyboard.SpaceBarText.ofNames(
            "en_dvorak", "English (Dvorak)", listOf("en_qwerty_custom1" to "My keys", "en_dvorak" to "English (Dvorak)"), names::get,
        )
        assertEquals("English" to "Dvorak", dvorak.language to dvorak.variant)
    }

    @Test
    fun splitModeNeverGivesAKeyLessThanNoWidth() {
        // a row of the space bar narrower than the rules allow (an old or hand-made file): no key gets a negative width
        val d = copy("en_qwerty")
        val narrow = d.copy(rows = d.rows.dropLast(1) + listOf(listOf(DraftKey(DraftKind.SPACE, width = 0.5f), DraftKey(DraftKind.ENTER, width = 0.5f))))
        val layout = CustomLayoutCompiler.parse("en_qwerty_custom1", narrow, repo.get("en_qwerty"))!!
        val split = io.github.namanwtf.kaon.keyboard.SplitLayouts.build(layout, repeatMiddle = false)!!
        for (row in split.layout.rows) for (k in row.keys) assertTrue(k.weight >= 0f, "${k.type} ${k.weight}")
    }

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
