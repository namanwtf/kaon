package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The split keyboard on the JVM: when it is split ([SplitDecision]), how a page is cut ([SplitLayouts]) and where its keys go
 * ([KeyboardGeometry.layoutSplit]), for every shipped language and page.
 */
class SplitKeyboardTest {
    /** The narrowest a small key beside the space bar may become, in key widths. */
    private val MIN_SMALL_KEY = 0.6f

    private val PINNED = listOf("full.c5e09bd2", "split-repeat.71c67b25", "split.cee24b04", "full.c4b03cd4", "full.ecde1115")

    private val repo = SwipeTestSupport.repo

    // an 840 dp wide window at density 2, the view's usual gaps and padding
    private val density = 2f
    private val viewW = 1680f
    private val padH = 6f
    private val hGap = 10f
    private val rowH = 150f

    private fun page(
        lang: String, layer: LayerKind, numberRow: Boolean = false, voice: Boolean = false, emoji: Boolean = false,
        language: Boolean = true, field: FieldVariant = FieldVariant.TEXT,
    ) = repo.resolve(lang, layer, field, numberRow, voiceKey = voice, emojiKey = emoji, languageKey = language)

    private fun unitFor(s: SplitLayout) = SplitSizing.halfPx(viewW - 2 * padH, density) / s.maxHalf

    private fun splitGeometry(s: SplitLayout, unit: Float = unitFor(s)) = KeyboardGeometry().also {
        it.layoutSplit(s, viewW, 0f, viewW, rowH, hGap, 10f, padH, 8f, unit, unit * SplitSizing.REACH_KEYS)
    }

    /** Every letters page of every language: each kind of field, with and without the number row, mic, emoji and globe keys. */
    private fun letterPages(): List<KeyboardLayout> {
        val out = LinkedHashMap<String, KeyboardLayout>()
        for (lang in repo.languageIds) for (field in FieldVariant.entries) for (numberRow in listOf(false, true))
            for (voice in listOf(false, true)) for (emoji in listOf(false, true)) for (language in listOf(true, false)) {
                val p = page(lang, LayerKind.LETTERS, numberRow, voice, emoji, language, field)
                out["$lang|$field|$numberRow|$voice|$emoji|$language"] = p
            }
        return out.values.toList()
    }

    /** Every page that is split: [letterPages] and the symbols pages, with and without the globe key. */
    private fun allPages(): List<KeyboardLayout> {
        val out = ArrayList<KeyboardLayout>(letterPages())
        for (lang in repo.languageIds) for (language in listOf(true, false)) {
            out += page(lang, LayerKind.SYMBOLS1, language = language)
            out += page(lang, LayerKind.SYMBOLS2, language = language)
        }
        return out
    }

    private fun describe(p: KeyboardLayout) = p.id + " " + p.rows.last().keys.joinToString(" ") { (if (it.type == KeyType.LETTER || it.type == KeyType.TEXT) it.text else it.type.name.lowercase()) + "/" + it.weight }

    private fun halves(s: SplitLayout, row: Int): Pair<List<String>, List<String>> {
        val keys = s.layout.rows[row].keys.filter { it.type != KeyType.GAP }
        val cut = s.layout.rows[row].keys.take(s.rightFrom[row]).count { it.type != KeyType.GAP }
        fun name(k: KeyDef) = if (k.type == KeyType.LETTER || k.type == KeyType.TEXT) k.text else k.type.name.lowercase()
        return keys.take(cut).map(::name) to keys.drop(cut).map(::name)
    }

    // ---- the decision ----

    @Test fun automaticSplitsTheUnfoldedScreenAndBigScreensHeldSideways() {
        val auto = SplitMode.AUTO
        assertFalse(SplitDecision.shouldSplit(auto, 411f, 891f, 411), "a phone, or a foldable's cover screen")
        assertFalse(SplitDecision.shouldSplit(auto, 891f, 411f, 411), "a phone held sideways is wide but not a big screen")
        assertTrue(SplitDecision.shouldSplit(auto, 690f, 829f, 690), "the unfolded inner screen held upright (near square)")
        assertTrue(SplitDecision.shouldSplit(auto, 841f, 701f, 701), "the unfolded inner screen turned")
        assertFalse(SplitDecision.shouldSplit(auto, 800f, 1280f, 800), "a tablet held upright stays whole")
        assertTrue(SplitDecision.shouldSplit(auto, 1280f, 800f, 800), "a tablet held sideways")
        assertFalse(SplitDecision.shouldSplit(auto, 840f, 0f, 700), "no window height known: whole")
    }

    @Test fun alwaysOnBigScreensSplitsEveryBigScreenAndOffNothing() {
        assertTrue(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, 800f, 1280f, 800))
        assertTrue(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, 840f, 0f, 700))
        assertFalse(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, 411f, 891f, 411), "never on a phone")
        assertFalse(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, 891f, 411f, 411), "never on a phone held sideways")
        for ((w, h, s) in listOf(Triple(690f, 829f, 690), Triple(1280f, 800f, 800), Triple(411f, 891f, 411))) {
            assertFalse(SplitDecision.shouldSplit(SplitMode.OFF, w, h, s), "Off never splits ($w x $h)")
        }
    }

    @Test fun automaticKeepsOneHandedModeAndAChosenWidthAlwaysDoesNot() {
        assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 690f, 829f, 690, oneHanded = true), "one-handed mode chosen")
        for (w in listOf(BigScreenWidth.LEFT, BigScreenWidth.RIGHT, BigScreenWidth.FULL)) {
            assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 690f, 829f, 690, width = w), "$w chosen")
            assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 1280f, 800f, 800, width = w), "$w chosen, held sideways")
            assertTrue(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, 690f, 829f, 690, oneHanded = true, width = w))
        }
        assertTrue(SplitDecision.shouldSplit(SplitMode.AUTO, 690f, 829f, 690, oneHanded = false, width = BigScreenWidth.COMFORTABLE))
    }

    @Test fun theWidthClassDecidesNotTheDevice() {
        assertEquals(WidthClass.COMPACT, WidthClass.of(599.9f))
        assertEquals(WidthClass.MEDIUM, WidthClass.of(600f))
        assertEquals(WidthClass.MEDIUM, WidthClass.of(839.9f))
        assertEquals(WidthClass.EXPANDED, WidthClass.of(840f))
        assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 599f, 700f, 800), "compact width (a narrow window on a big display)")
        assertTrue(SplitDecision.shouldSplit(SplitMode.AUTO, 600f, 700f, 600), "the first medium width, near square")
        assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 700f, 700f, 599), "a display whose smallest side is a phone's")
        // the near-square limit
        assertTrue(SplitDecision.shouldSplit(SplitMode.AUTO, 700f, 700f * SplitDecision.NEAR_SQUARE_MAX_RATIO, 700))
        assertFalse(SplitDecision.shouldSplit(SplitMode.AUTO, 700f, 700f * SplitDecision.NEAR_SQUARE_MAX_RATIO + 1f, 700))
    }

    @Test fun modesHaveStableIdsAndUnknownMeansAutomatic() {
        assertEquals(listOf("auto", "big_screens", "off"), SplitMode.entries.map { it.id })
        for (m in SplitMode.entries) assertEquals(m, SplitMode.fromId(m.id))
        assertEquals(SplitMode.AUTO, SplitMode.fromId(null))
        assertEquals(SplitMode.AUTO, SplitMode.fromId("sideways"))
    }

    @Test fun eachHalfIsAThumbsReachAndTheGapNeverCloses() {
        assertEquals(300f, SplitSizing.halfDp(1268f), 0.01f, "a big tablet: halves at most 300 dp")
        assertEquals(276f, SplitSizing.halfDp(600f), 0.01f, "a 600 dp window: what is left after a 48 dp gap")
        for (w in listOf(600f, 673f, 700f, 840f, 1280f)) assertTrue(w - 2 * SplitSizing.halfDp(w) >= SplitSizing.MIN_GAP_DP - 0.01f)
        assertEquals(BigScreen.rowBoost(600f), SplitSizing.rowBoost(840f), 0.0001f, "keys as tall as on the 600 dp centred keyboard")
    }

    // ---- the cut ----

    @Test fun qwertyRepeatsGAndVOnBothHalvesAndCutsTheSpaceBar() {
        val s = assertNotNull(SplitLayouts.build(page("en_qwerty", LayerKind.LETTERS), repeatMiddle = true))
        assertEquals(listOf("q", "w", "e", "r", "t") to listOf("y", "u", "i", "o", "p"), halves(s, 0))
        assertEquals(listOf("a", "s", "d", "f", "g") to listOf("g", "h", "j", "k", "l"), halves(s, 1))
        assertEquals(listOf("shift", "z", "x", "c", "v") to listOf("v", "b", "n", "m", "delete"), halves(s, 2))
        assertEquals(listOf("layer_switch", "language_switch", "comma", "space") to listOf("space", "period", "enter"), halves(s, 3))
        assertEquals(SplitLayouts.VARIANT_SPLIT_REPEAT, s.variant)
        assertEquals(5.5f, s.maxHalf, 0.001f, "the middle row: its indent, A to G")
    }

    @Test fun withoutRepeatingACutKeyGoesToTheSideTheScriptStartsFrom() {
        val s = assertNotNull(SplitLayouts.build(page("en_qwerty", LayerKind.LETTERS), repeatMiddle = false))
        assertEquals(listOf("a", "s", "d", "f", "g") to listOf("h", "j", "k", "l"), halves(s, 1))
        assertEquals(listOf("shift", "z", "x", "c", "v") to listOf("b", "n", "m", "delete"), halves(s, 2))
        assertEquals(SplitLayouts.VARIANT_SPLIT, s.variant)
        assertFalse(s.second.any { it } && s.layout.keys.withIndex().any { (i, k) -> s.second[i] && k.type != KeyType.SPACE }, "only the space bar is in two pieces")
    }

    /** True when key [i] of the split page is on its right half. */
    private fun onRight(s: SplitLayout, i: Int): Boolean {
        var k = 0
        for ((r, row) in s.layout.rows.withIndex()) {
            val count = row.keys.count { it.type != KeyType.GAP }
            if (i < k + count) return i - k >= row.keys.take(s.rightFrom[r]).count { it.type != KeyType.GAP }
            k += count
        }
        error("no key $i")
    }

    @Test fun rightToLeftTiesGoRightAndTheLanguageNameStaysOnOneSpaceBar() {
        for (lang in listOf("ar_standard", "he_standard")) {
            val base = page(lang, LayerKind.LETTERS)
            assertTrue(base.rtl)
            val s = assertNotNull(SplitLayouts.build(base, repeatMiddle = false))
            var ties = 0
            var id = 0
            for (row in base.rows) {
                var x = 0f
                val middle = row.totalWeight / 2
                for (key in row.keys) {
                    val a = x
                    x += key.weight
                    if (key.type == KeyType.GAP) continue
                    val me = id++
                    if (key.type == KeyType.SPACE || a >= middle || x <= middle || kotlin.math.abs((middle - a) - (x - middle)) > 1e-3f) continue
                    ties++
                    assertTrue(onRight(s, s.source.indexOf(me)), "$lang: '${key.text}', cut in its middle, goes to the right half")
                }
            }
            assertTrue(ties > 0, "$lang has a key cut in its middle")
            val spaces = s.layout.keys.indices.filter { s.layout.keys[it].type == KeyType.SPACE }
            assertEquals(2, spaces.size)
        }
        val ltr = SplitLayouts.build(page("en_qwerty", LayerKind.LETTERS), repeatMiddle = false)!!
        assertFalse(onRight(ltr, ltr.layout.keys.indexOfFirst { it.type == KeyType.LETTER && it.text == "g" }), "left to right: G goes left")
    }

    @Test fun theLanguageNameGoesOnTheLargerPieceOfTheSpaceBar() {
        var unequal = 0
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val spaces = s.layout.keys.indices.filter { s.layout.keys[it].type == KeyType.SPACE }
            if (spaces.size != 2) continue
            val (a, b) = spaces.map { s.layout.keys[it].weight }
            val label = SplitLayouts.labelledSpace(s.layout)
            when {
                a > b + 1e-3f -> { unequal++; assertEquals(spaces[0], label, "${describe(p)}: the left piece is larger") }
                b > a + 1e-3f -> { unequal++; assertEquals(spaces[1], label, "${describe(p)}: the right piece is larger") }
                else -> assertEquals(if (p.rtl) spaces[1] else spaces[0], label, "${describe(p)}: equal pieces, the side the script starts from")
            }
        }
        assertTrue(unequal > 0)
        // a whole page: its one space bar
        val whole = page("en_qwerty", LayerKind.LETTERS)
        assertEquals(whole.keys.indexOfFirst { it.type == KeyType.SPACE }, SplitLayouts.labelledSpace(whole))
        // en_qwerty: comma on the left beside the bar, period on the right, the right piece is larger
        val s = SplitLayouts.build(page("en_qwerty", LayerKind.LETTERS, voice = true), true)!!
        val spaces = s.layout.keys.indices.filter { s.layout.keys[it].type == KeyType.SPACE }
        assertTrue(s.layout.keys[spaces[1]].weight > s.layout.keys[spaces[0]].weight, describe(s.layout))
        assertEquals(spaces[1], SplitLayouts.labelledSpace(s.layout))
    }

    @Test fun knownVariantsStayTheSame() {
        // learned touch data is kept per variant: these strings must not change unless the keys do. If this fails after a
        // change that did not touch these pages' keys (a KeyType renamed, the hash changed), that data would be orphaned.
        val letters = page("en_qwerty", LayerKind.LETTERS)
        val numberRow = page("en_qwerty", LayerKind.LETTERS, numberRow = true)
        val got = listOf(
            SplitLayouts.variantOf(SplitLayouts.VARIANT_FULL, letters),
            SplitLayouts.variantOf(SplitLayouts.VARIANT_SPLIT_REPEAT, SplitLayouts.build(letters, true)!!.layout),
            SplitLayouts.variantOf(SplitLayouts.VARIANT_SPLIT, SplitLayouts.build(letters, false)!!.layout),
            SplitLayouts.variantOf(SplitLayouts.VARIANT_FULL, numberRow),
            SplitLayouts.variantOf(SplitLayouts.VARIANT_FULL, page("ar_standard", LayerKind.LETTERS)),
        )
        assertEquals(PINNED, got)
    }

    @Test fun numberAndPhonePadsAreNeverSplit() {
        for (layer in listOf(LayerKind.NUMERIC, LayerKind.PHONE)) {
            assertFalse(SplitLayouts.splits(layer))
            assertNull(SplitLayouts.build(page("en_qwerty", layer), repeatMiddle = true))
        }
        assertTrue(SplitLayouts.splits(LayerKind.LETTERS) && SplitLayouts.splits(LayerKind.SYMBOLS1) && SplitLayouts.splits(LayerKind.SYMBOLS2))
    }

    @Test fun everyPageKeepsEveryKeyWithAStableIdAndItsOrder() {
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = assertNotNull(SplitLayouts.build(p, repeat), p.id)
            assertEquals(p.id, s.layout.id, "the split page keeps the page's id")
            assertEquals(p.rows.size, s.layout.rows.size)
            assertEquals(s.layout.keys.size, s.source.size)
            assertEquals(p.keys.indices.toSet(), s.source.toSet(), "${p.id}: every key is on a half")
            val firsts = s.source.filterIndexed { i, _ -> !s.second[i] }
            assertEquals(p.keys.indices.toList(), firsts, "${p.id}: each key once in reading order, its copies aside")
            for (i in s.layout.keys.indices) {
                val k = s.layout.keys[i]
                val b = p.keys[s.source[i]]
                assertEquals(b.type, k.type, "${p.id} key $i")
                assertEquals(b.text, k.text, "${p.id} key $i")
                if (s.second[i]) assertTrue(k.type == KeyType.SPACE || (repeat && k.isTypingKey), "${p.id}: only typing keys and the space bar come twice")
            }
            for (r in p.rows.indices) assertEquals(p.rows[r].totalWeight, s.layout.rows[r].totalWeight - (s.leftEnd[r] - s.rightStart[r]), 1e-3f, "${p.id} row $r: no width lost")
        }
    }

    /** Row of key [i] of the split page. */
    private fun rowOf(s: SplitLayout, i: Int): Int {
        var k = 0
        for ((r, row) in s.layout.rows.withIndex()) {
            k += row.keys.count { it.type != KeyType.GAP }
            if (i < k) return r
        }
        error("no key $i")
    }

    @Test fun everyPageHasAPieceOfTheSpaceBarOnEachHalf() {
        var narrowedRows = 0
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val r = s.layout.rows.indexOfFirst { row -> row.keys.any { it.type == KeyType.SPACE } }
            if (r < 0) continue
            val row = s.layout.rows[r].keys
            val left = row.take(s.rightFrom[r])
            val right = row.drop(s.rightFrom[r])
            val half = p.rows[r].totalWeight / 2
            for ((side, keys) in listOf("left" to left, "right" to right)) {
                val space = keys.filter { it.type == KeyType.SPACE }
                assertEquals(1, space.size, "${describe(p)}: one piece of the space bar on the $side half")
                assertTrue(space[0].weight >= SplitLayouts.MIN_SPACE_PIECE - 1e-3f, "${describe(p)}: the $side piece is at least a key wide: ${space[0].weight}")
                assertEquals(half, keys.sumOf { it.weight.toDouble() }.toFloat(), 1e-3f, "${describe(p)}: the $side half is half the row")
            }
            // the small keys keep their side and order, and stay big enough to hit
            val baseRow = p.rows[r].keys
            val spaceAt = baseRow.indexOfFirst { it.type == KeyType.SPACE }
            assertEquals(baseRow.take(spaceAt).map { it.type to it.text }, left.dropLast(1).map { it.type to it.text }, describe(p))
            assertEquals(baseRow.drop(spaceAt + 1).map { it.type to it.text }, right.drop(1).map { it.type to it.text }, describe(p))
            for (k in row) if (k.type != KeyType.GAP && k.type != KeyType.SPACE) {
                assertTrue(k.weight >= MIN_SMALL_KEY, "${describe(p)}: ${k.type} ${k.text} narrowed to ${k.weight}")
            }
            if (row.any { it.type != KeyType.SPACE && baseRow.none { b -> b.type == it.type && b.text == it.text && b.weight == it.weight } }) narrowedRows++
        }
        assertTrue(narrowedRows > 0, "some pages need their small keys narrowed (email and url fields with the globe key)")
    }

    // ---- the geometry ----

    @Test fun everyPageLaysOutAsTwoHalvesAgainstTheEdgesWithAnEmptyMiddle() {
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val u = unitFor(s)
            val g = splitGeometry(s, u)
            val half = SplitSizing.halfPx(viewW - 2 * padH, density)
            val leftEdge = padH
            val rightEdge = viewW - padH
            assertTrue(g.isSplit)
            assertEquals(s.layout.keys.size, g.keyCount)
            var row = 0
            var k = 0
            for ((r, rowDef) in s.layout.rows.withIndex()) {
                val firstOfRow = k
                val leftCount = rowDef.keys.take(s.rightFrom[r]).count { it.type != KeyType.GAP }
                val count = rowDef.keys.count { it.type != KeyType.GAP }
                for (j in 0 until count) {
                    val i = firstOfRow + j
                    if (j < leftCount) assertTrue(g.left[i] >= leftEdge - 0.5f && g.right[i] <= leftEdge + half + 0.5f, "${p.id} key $i on the left half")
                    else assertTrue(g.left[i] >= rightEdge - half - 0.5f && g.right[i] <= rightEdge + 0.5f, "${p.id} key $i on the right half")
                    assertEquals(i, g.keyAt(g.centerX(i), g.centerY(i)), "${p.id}: a touch on key $i types it")
                }
                if (leftCount in 1 until count) {
                    assertEquals(-1, g.keyAt(viewW / 2, g.centerY(firstOfRow)), "${p.id} row $r: the middle of the gap is empty")
                    // a thumb that overshoots a little still hits the last key of its half
                    val lastLeft = firstOfRow + leftCount - 1
                    assertEquals(lastLeft, g.keyAt(g.right[lastLeft] + hGap, g.centerY(lastLeft)))
                    assertEquals(lastLeft + 1, g.keyAt(g.left[lastLeft + 1] - hGap, g.centerY(lastLeft)))
                }
                k += count
                row++
            }
        }
    }

    @Test fun eachKeyKeepsItsPlaceOnTheWholeKeyboard() {
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val u = unitFor(s)
            val g = splitGeometry(s, u)
            // where each key starts on the whole page, in key widths
            val start = FloatArray(p.keys.size)
            var k = 0
            for (row in p.rows) {
                var x = 0f
                for (key in row.keys) { if (key.type != KeyType.GAP) start[k++] = x; x += key.weight }
            }
            // the space bar's row may have its small keys narrowed to leave a piece of the bar on each half: those keep their
            // order and side (everyPageHasAPieceOfTheSpaceBarOnEachHalf) but not their exact place
            val narrowed = (0 until g.keyCount).filter { s.layout.keys[it].type != KeyType.SPACE && s.layout.keys[it].weight != p.keys[s.source[it]].weight }
                .map { rowOf(s, it) }.toSet()
            for (i in 0 until g.keyCount) {
                if (s.second[i] || rowOf(s, i) in narrowed) continue
                assertEquals(padH + start[s.source[i]] * u + hGap / 2, g.unsplitLeft(i), 0.05f, "${p.id} key $i")
                if (s.layout.keys[i].type != KeyType.SPACE) {
                    assertEquals(p.keys[s.source[i]].weight * u - hGap, g.unsplitRight(i) - g.unsplitLeft(i), 0.05f)
                }
            }
        }
    }

    @Test fun theWayBackToTheWholeKeyboardKeepsTheOrderOfTheKeys() {
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val g = splitGeometry(s)
            var k = 0
            for ((r, rowDef) in s.layout.rows.withIndex()) {
                val count = rowDef.keys.count { it.type != KeyType.GAP }
                if (count == 0) continue
                val y = g.centerY(k)
                var prev = Float.NEGATIVE_INFINITY
                var x = 0f
                while (x <= viewW) {
                    val ux = g.toUnsplitX(x, y)
                    assertTrue(ux >= prev - 1e-3f, "${p.id} row $r: monotonic at $x")
                    prev = ux
                    x += 3f
                }
                // the centre of every key (both copies of a repeated one) lands on that key of the whole keyboard
                for (j in 0 until count) {
                    val i = k + j
                    val first = (0 until g.keyCount).first { !s.second[it] && s.source[it] == s.source[i] }
                    val ux = g.toUnsplitX(g.centerX(i), y)
                    assertTrue(ux >= g.unsplitLeft(first) - hGap && ux <= unsplitEnd(s, g, first) + hGap, "${p.id} row $r key $i maps onto its key")
                }
                k += count
            }
        }
    }

    @Test fun aStraightVerticalStrokeOnAHalfStaysContinuousWhereRowsOfDifferentWidthsMeet() {
        // Bulgarian (BDS) has rows of 10, 11 and 11 keys: on the right half each row moves back by another shift
        val bds = SplitLayouts.build(page("bg_bds", LayerKind.LETTERS), true)!!
        val gb = splitGeometry(bds)
        val ub = unitFor(bds)
        val xr = viewW - padH - 2.5f * ub
        val boundary = 8f + rowH
        assertTrue(kotlin.math.abs(gb.toUnsplitX(xr, boundary - 10f) - gb.toUnsplitX(xr, boundary + 10f)) < 0.25f * ub, "no jump of a key at the row boundary")
        for (p in allPages()) for (repeat in listOf(true, false)) {
            val s = SplitLayouts.build(p, repeat)!!
            val g = splitGeometry(s)
            val u = unitFor(s)
            // on each half, away from the gap: a step of 2 px down moves the point by at most its share of the rows' offset
            val xs = listOf(padH + 0.5f * u, padH + 2f * u, viewW - padH - 2f * u, viewW - padH - 0.5f * u)
            for (r in 0 until s.layout.rows.size - 1) {
                val maxStep = kotlin.math.abs(rowShift(s, r, u) - rowShift(s, r + 1, u)) * 2f / rowH + 0.01f * u
                var y = 8f + r * rowH + rowH / 2
                while (y < 8f + (r + 1) * rowH + rowH / 2) {
                    for (x in xs) {
                        val step = kotlin.math.abs(g.toUnsplitX(x, y + 2f) - g.toUnsplitX(x, y))
                        assertTrue(step <= maxStep, "${p.id} rows $r-${r + 1} at x $x y $y: moved $step for 2 px down (at most $maxStep)")
                    }
                    y += 2f
                }
            }
        }
    }

    /** How far the right half of row [r] is moved right by the split. */
    private fun rowShift(s: SplitLayout, r: Int, u: Float) = (viewW - 2 * padH) - s.rowWeight[r] * u

    /** Right edge of key [i] on the whole keyboard (for a cut space bar, the end of its last piece). */
    private fun unsplitEnd(s: SplitLayout, g: KeyboardGeometry, i: Int): Float =
        (0 until g.keyCount).filter { s.source[it] == s.source[i] }.maxOf { g.unsplitRight(it) }

    @Test fun aWholeKeyboardIsLaidOutExactlyAsBefore() {
        val p = page("en_qwerty", LayerKind.LETTERS)
        val a = KeyboardGeometry().also { it.layout(p, viewW, 0f, viewW, rowH, hGap, 10f, padH, 8f) }
        // the same geometry object after a split, laid out whole again
        val b = splitGeometry(SplitLayouts.build(p, true)!!)
        b.layout(p, viewW, 0f, viewW, rowH, hGap, 10f, padH, 8f)
        assertFalse(b.isSplit)
        for (i in 0 until a.keyCount) {
            assertEquals(a.left[i], b.left[i]); assertEquals(a.right[i], b.right[i])
            assertEquals(a.left[i], b.unsplitLeft(i))
        }
        for (x in 0 until viewW.toInt() step 7) for (y in listOf(80f, 230f, 380f, 530f)) {
            assertEquals(a.keyAt(x.toFloat(), y), b.keyAt(x.toFloat(), y))
            assertEquals(x.toFloat(), b.toUnsplitX(x.toFloat(), y))
        }
    }

    @Test fun splitPlanUsesTheWholeWidthWithTheRowsOfACentredKeyboard() {
        val plan = BigScreen.Plan()
        BigScreen.planSplit(1680, 2f, plan)
        assertEquals(0, plan.left); assertEquals(1680, plan.width); assertEquals(0, plan.right)
        assertTrue(plan.big)
        assertEquals(SplitSizing.rowBoost(840f), plan.rowBoost, 0.0001f)
    }
}
