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

    /**
     * Every letters page of every language that is split: each kind of field, with and without the number row, mic, emoji and
     * globe keys (a flick pad, the Japanese 12 keys, stays whole: flickPadsStayWholeLikeANumberPad).
     */
    private fun letterPages(): List<KeyboardLayout> {
        val out = LinkedHashMap<String, KeyboardLayout>()
        for (lang in repo.languageIds) for (field in FieldVariant.entries) for (numberRow in listOf(false, true))
            for (voice in listOf(false, true)) for (emoji in listOf(false, true)) for (language in listOf(true, false)) {
                val p = page(lang, LayerKind.LETTERS, numberRow, voice, emoji, language, field)
                if (!p.flick) out["$lang|$field|$numberRow|$voice|$emoji|$language"] = p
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

    private fun screen(w: Float, h: Float, scale: Float = 1f, inches: Float = 0f) = ScreenShape(w, h, scale, inches)
    private fun auto(w: Float, h: Float, scale: Float = 1f, inches: Float = 0f) = SplitDecision.shouldSplit(SplitMode.AUTO, screen(w, h, scale, inches))

    @Test fun automaticSplitsTheUnfoldedScreenAndBigScreensHeldSideways() {
        assertFalse(auto(411f, 891f), "a phone, or a foldable's cover screen")
        assertFalse(auto(891f, 411f), "a phone held sideways is wide but short")
        assertTrue(auto(690f, 829f), "the unfolded inner screen held upright (near square)")
        assertTrue(auto(841f, 701f), "the unfolded inner screen turned")
        assertFalse(auto(800f, 1280f), "a tablet held upright stays whole")
        assertTrue(auto(1280f, 800f), "a tablet held sideways")
        assertFalse(auto(840f, 0f), "no screen height known: whole")
        assertEquals(SplitVerdict.UNKNOWN, SplitDecision.decide(SplitMode.AUTO, screen(840f, 0f)))
        assertEquals(SplitVerdict.PHONE_SIZED, SplitDecision.decide(SplitMode.AUTO, screen(891f, 411f)))
        assertEquals(SplitVerdict.TABLET_UPRIGHT, SplitDecision.decide(SplitMode.AUTO, screen(800f, 1280f)))
        assertEquals(SplitVerdict.SPLIT, SplitDecision.decide(SplitMode.AUTO, screen(690f, 829f)))
    }

    @Test fun alwaysOnBigScreensSplitsEveryBigScreenAndOffNothing() {
        assertTrue(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, screen(800f, 1280f)))
        assertFalse(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, screen(840f, 0f)), "no screen size known: whole")
        assertFalse(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, screen(411f, 891f)), "never on a phone")
        assertFalse(SplitDecision.shouldSplit(SplitMode.BIG_SCREENS, screen(891f, 411f)), "never on a phone held sideways")
        for ((w, h) in listOf(690f to 829f, 1280f to 800f, 411f to 891f, 571f to 656f)) {
            assertFalse(SplitDecision.shouldSplit(SplitMode.OFF, screen(w, h)), "Off never splits ($w x $h)")
            assertEquals(SplitVerdict.OFF, SplitDecision.decide(SplitMode.OFF, screen(w, h)))
        }
    }

    /**
     * Screens of real foldables, phones and small tablets (docs/BIG_SCREENS.md, "Screen sizes"): pixels and the default density,
     * then every display size from the smallest (0.85) to the largest (1.5) that Android offers. Automatic splits every
     * unfolded inner screen in both orientations at every display size, and never a cover screen or a phone; a tablet splits
     * when it is held sideways.
     */
    @Test fun theScreensOfRealDevicesAtEveryDisplaySize() {
        // name, short side px, long side px, default dpi, diagonal in inches, what Automatic does upright, sideways
        class Device(val name: String, val shortPx: Int, val longPx: Int, val dpi: Int, val diagonal: Float, val upright: Boolean, val sideways: Boolean) {
            val inches: Float get() = shortPx / (kotlin.math.hypot(shortPx.toFloat(), longPx.toFloat()) / diagonal)
            val foldable: Boolean get() = name.endsWith("inner") || name.endsWith("cover")
        }
        val devices = listOf(
            Device("Galaxy Z Fold5 inner", 1812, 2176, 420, 7.6f, true, true),
            Device("Galaxy Z Fold5 cover", 904, 2316, 420, 6.2f, false, false),
            Device("Galaxy Z Fold6 inner", 1856, 2160, 420, 7.6f, true, true),
            Device("Galaxy Z Fold6 cover", 968, 2376, 420, 6.3f, false, false),
            Device("Pixel Fold inner", 1840, 2208, 420, 7.6f, true, true),
            Device("Pixel Fold cover", 1080, 2092, 420, 5.8f, false, false),
            Device("Pixel 9 Pro Fold inner", 2076, 2152, 420, 8.0f, true, true),
            Device("Pixel 9 Pro Fold cover", 1080, 2424, 420, 6.3f, false, false),
            Device("OnePlus Open inner", 2268, 2440, 480, 7.82f, true, true),
            Device("OnePlus Open cover", 1116, 2484, 480, 6.31f, false, false),
            Device("Honor Magic V2 / V3 inner", 2156, 2344, 480, 7.92f, true, true),
            Device("Honor Magic V2 / V3 cover", 1060, 2376, 480, 6.43f, false, false),
            Device("vivo X Fold3 inner", 2200, 2480, 480, 8.03f, true, true),
            Device("vivo X Fold3 cover", 1172, 2748, 480, 6.53f, false, false),
            Device("Tecno Phantom V Fold / Fold2 inner", 2000, 2296, 480, 7.85f, true, true),
            Device("Tecno Phantom V Fold / Fold2 cover", 1080, 2550, 480, 6.42f, false, false),
            Device("Pixel 9", 1080, 2424, 420, 6.3f, false, false),
            Device("Pixel 9 Pro XL", 1344, 2992, 480, 6.8f, false, false),
            Device("Galaxy S24", 1080, 2340, 450, 6.2f, false, false),
            Device("a 6.7 in phone", 1080, 2400, 420, 6.7f, false, false),
            Device("Motorola Razr+ cover (a flip phone)", 1080, 1272, 420, 4.0f, false, false),
            Device("Galaxy Tab A9, 8.7 in", 800, 1340, 213, 8.7f, false, true),
            Device("Lenovo Tab M8, 8 in", 800, 1280, 213, 8.0f, false, true),
            Device("Lenovo Legion Y700, 8.8 in", 1600, 2560, 320, 8.8f, false, true),
            Device("Pixel Tablet", 1600, 2560, 320, 10.95f, false, true),
        )
        for (d in devices) for (scale in listOf(0.85f, 1f, 1.1f, 1.2f, 1.3f, 1.5f)) {
            val density = d.dpi * scale / 160f
            val short = d.shortPx / density
            val long = d.longPx / density
            assertEquals(d.upright, auto(short, long, scale), "${d.name} upright, display size x$scale (${short.toInt()} x ${long.toInt()} dp)")
            assertEquals(d.sideways, auto(long, short, scale), "${d.name} sideways, display size x$scale")
            // the same with the physical size the display reports: it agrees
            assertEquals(d.upright, auto(short, long, scale, d.inches), "${d.name} upright at x$scale, ${d.inches} in")
            assertEquals(d.sideways, auto(long, short, scale, d.inches), "${d.name} sideways at x$scale, ${d.inches} in")
            // every screen that splits has room for two halves of five keys at least as wide as a phone's
            for (w in listOfNotNull(short.takeIf { d.upright }, long.takeIf { d.sideways })) {
                assertTrue(w >= SplitDecision.MIN_KEYBOARD_DP, "${d.name} at x$scale: $w dp")
                assertTrue(SplitSizing.halfDp(w - 4f) >= 190f, "${d.name} at x$scale: halves of ${SplitSizing.halfDp(w - 4f)} dp")
            }
        }
    }

    /**
     * The phone's default density (`DENSITY_DEVICE_STABLE`, one number for the whole phone) is not always the default density
     * of the screen the keyboard is on: a foldable's two screens can have different ones. Both ways, 420 against 480 and 480
     * against 640, at every display size: with the physical size the display reports, every inner screen still splits where
     * the keyboard has room for two halves ([SplitDecision.MIN_KEYBOARD_DP]), and no cover screen does.
     */
    @Test fun aDefaultDensityThatIsNotTheScreensOwnBothWays() {
        val foldables = listOf(
            // name, short px, long px, the screen's own default dpi, diagonal
            Triple("Galaxy Z Fold5 inner", intArrayOf(1812, 2176, 420), 7.6f), Triple("Galaxy Z Fold5 cover", intArrayOf(904, 2316, 420), 6.2f),
            Triple("Pixel Fold inner", intArrayOf(1840, 2208, 420), 7.6f), Triple("Pixel Fold cover", intArrayOf(1080, 2092, 420), 5.8f),
            Triple("OnePlus Open inner", intArrayOf(2268, 2440, 480), 7.82f), Triple("OnePlus Open cover", intArrayOf(1116, 2484, 480), 6.31f),
            Triple("Tecno Phantom V Fold2 inner", intArrayOf(2000, 2296, 480), 7.85f), Triple("Tecno Phantom V Fold2 cover", intArrayOf(1080, 2550, 480), 6.42f),
            Triple("Motorola Razr+ cover", intArrayOf(1080, 1272, 420), 4.0f),
        )
        // (the screen's own default, the phone's default) both ways
        val pairs = listOf(420 to 480, 480 to 420, 480 to 640, 640 to 480)
        for ((name, px, diagonal) in foldables) for ((own, stable) in pairs) for (displaySize in listOf(0.85f, 1f, 1.5f)) {
            val (shortPx, longPx) = px[0] to px[1]
            val inches = shortPx / (kotlin.math.hypot(shortPx.toFloat(), longPx.toFloat()) / diagonal)
            val dpi = (own * displaySize).toInt()
            val density = dpi / 160f
            val scale = ScreenShapes.sizeScale(dpi, stable)
            val inner = name.endsWith("inner")
            for ((w, h) in listOf(shortPx / density to longPx / density, longPx / density to shortPx / density)) {
                // a known limit (docs/BIG_SCREENS.md): the largest display size on a screen whose own default is 640 where the
                // phone's is 480 is 2 times the phone's default, more than any display size, so it is not believed and the
                // screen is judged as drawn, 302 to 406 dp across: whole
                val believed = dpi / stable.toFloat() <= ScreenShapes.MAX_SIZE_SCALE
                assertEquals(
                    inner && believed && w >= SplitDecision.MIN_KEYBOARD_DP, auto(w, h, scale, inches),
                    "$name, own default $own, phone's default $stable, display size x$displaySize: ${w.toInt()} x ${h.toInt()} dp, scale $scale, $inches in",
                )
            }
        }
    }

    /**
     * The physical size comes first when it is believed: a screen physically narrower than a tablet is never split, and one
     * as wide as an unfolded screen is, whatever its dp say; dots per inch that disagree with the dp are not believed.
     */
    @Test fun thePhysicalSizeComesFirstWhenItIsBelieved() {
        // a flip phone's cover screen with a lowered display size and a default density too high for it: big in dp, 2.7 in
        assertTrue(auto(576f, 587f), "by its dp alone it looks unfolded")
        assertFalse(auto(576f, 587f, 1f, 2.7f), "but it is 2.7 in across")
        // the Tecno's inner screen where the phone's default density is 640: small in dp, 5.2 in
        assertFalse(auto(500f, 574f), "by its dp alone it looks phone-sized")
        assertTrue(auto(500f, 574f, 1f, 5.16f), "but it is 5.2 in across")
        assertTrue(auto(574f, 500f, 1f, 5.16f), "turned")
        // physically wide but long and thin: the dp decide (a phone that reports far too few dots per inch)
        assertFalse(auto(411f, 914f, 1f, 4.6f))
        // the limits
        assertFalse(auto(960f, 600f, 1f, SplitDecision.PHYSICAL_NEVER_BELOW_IN - 0.01f), "a tablet's dp, under 3.3 in")
        assertTrue(auto(960f, 600f, 1f, SplitDecision.PHYSICAL_NEVER_BELOW_IN + 0.01f), "3.3 in: the dp decide, a tablet held sideways")
        // dots per inch that disagree with the dp are not believed: the dp decide
        assertFalse(auto(411f, 420f, 1f, 6.75f), "a flip cover reporting 160 dpi: 61 dp per inch")
        assertTrue(auto(1280f, 800f, 1f, 2.5f), "a tablet reporting 640 dpi: 320 dp per inch")
        assertEquals(0f, SplitDecision.believedInches(screen(411f, 420f, 1f, 6.75f)))
        assertEquals(2.5f, SplitDecision.believedInches(screen(411f, 891f, 1f, 2.5f)))
        assertEquals(0f, SplitDecision.believedInches(screen(411f, 891f)), "not known")
    }

    /** The physical length of a side, from the display's dots per inch, only when they are believable. */
    @Test fun inchesComeOnlyFromBelievableDotsPerInch() {
        assertEquals(2.571f, ScreenShapes.shortSideInches(1080f, 420f, 420f), 0.001f)
        assertEquals(5.155f, ScreenShapes.shortSideInches(2000f, 388f, 388f), 0.001f)
        assertEquals(0f, ScreenShapes.shortSideInches(1080f, 50f, 50f), "too few: not a real display")
        assertEquals(0f, ScreenShapes.shortSideInches(1080f, 900f, 900f), "too many")
        assertEquals(0f, ScreenShapes.shortSideInches(1080f, 420f, 300f), "the two directions disagree")
        assertEquals(0f, ScreenShapes.shortSideInches(0f, 420f, 420f))
    }

    /** The default density is not always known (or right): then the screen as drawn decides, and still never a phone. */
    @Test fun withoutTheDefaultDensityThePhonesStayWholeByTheirShape() {
        // a phone at the smallest display size: wide in dp, but long and thin
        assertFalse(auto(527f, 1173f), "Pixel 9 Pro XL at the smallest display size, upright")
        assertFalse(auto(1173f, 527f), "and sideways")
        assertTrue(auto(571f, 656f), "the Tecno's inner screen at 560 dpi")
        assertFalse(auto(484f, 570f), "a flip phone's cover screen at the smallest display size")
    }

    @Test fun theShapeDecidesNotTheDevice() {
        assertEquals(WidthClass.COMPACT, WidthClass.of(599.9f))
        assertEquals(WidthClass.MEDIUM, WidthClass.of(600f))
        assertEquals(WidthClass.MEDIUM, WidthClass.of(839.9f))
        assertEquals(WidthClass.EXPANDED, WidthClass.of(840f))
        // both sides at least UNFOLDED_MIN_SIDE_DP at the default display size, and not long and thin
        assertTrue(auto(520f, 520f))
        assertFalse(auto(519f, 600f))
        assertTrue(auto(520f * SplitDecision.UNFOLDED_MAX_ASPECT, 520f))
        assertFalse(auto(520f * SplitDecision.UNFOLDED_MAX_ASPECT + 1f, 520f))
        assertTrue(auto(1000f, 600f), "a tablet's short side: any aspect")
        assertTrue(auto(450f, 480f, scale = 1.2f), "a raised display size: 540 x 576 dp at the default size")
        assertFalse(auto(450f, 480f), "the same at the default display size is phone-sized")
        // the near-square limit for a big screen held upright
        assertTrue(auto(700f, 700f * SplitDecision.NEAR_SQUARE_MAX_RATIO))
        assertFalse(auto(700f, 700f * SplitDecision.NEAR_SQUARE_MAX_RATIO + 1f))
        // a keyboard too narrow for two halves
        assertEquals(SplitVerdict.TOO_NARROW, SplitDecision.decide(SplitMode.AUTO, screen(700f, 700f), keyboardWidthDp = 399f))
    }

    @Test fun theDisplaySizeScaleIsBelievedOnlyInTheRangePhonesOffer() {
        assertEquals(1f, ScreenShapes.sizeScale(420, 420))
        assertEquals(1.5f, ScreenShapes.sizeScale(630, 420), 0.001f)
        assertEquals(0.85f, ScreenShapes.sizeScale(357, 420), 0.001f)
        assertEquals(1f, ScreenShapes.sizeScale(480, 160), "3x: not a display size, a wrong default density")
        assertEquals(1f, ScreenShapes.sizeScale(0, 420))
        assertEquals(1f, ScreenShapes.sizeScale(420, 0))
        // below the range: held at its low end, never taken as 1, which would make the screen look bigger than it is
        assertEquals(ScreenShapes.MIN_SIZE_SCALE, ScreenShapes.sizeScale(300, 420), 0.001f)
        assertEquals(ScreenShapes.MIN_SIZE_SCALE, ScreenShapes.sizeScale(160, 640), 0.001f)
        assertEquals(1.75f, ScreenShapes.sizeScale(735, 420), 0.001f, "the high end itself is believed")
    }

    /**
     * A flip phone's square cover screen at density 300 where the phone's default density is 420 (a lowered display size,
     * or a default that is not the cover's own): 563 x 570 dp as drawn. The scale, 0.71, is held at 0.75, so at the default
     * display size it is 422 dp across: whole. Taking the scale as 1 would make it an unfolded screen and split it.
     */
    @Test fun aDefaultDensityTooHighForTheScreenCannotMakeAFlipCoverSplit() {
        val density = 300 / 160f
        val w = 1056 / density
        val h = 1069 / density
        val scale = ScreenShapes.sizeScale(300, 420)
        assertFalse(auto(w, h, scale), "${w.toInt()} x ${h.toInt()} dp at scale $scale")
        assertEquals(SplitVerdict.PHONE_SIZED, SplitDecision.decide(SplitMode.AUTO, screen(w, h, scale)))
    }

    @Test fun modesHaveStableIdsAndUnknownMeansAutomatic() {
        assertEquals(listOf("auto", "big_screens", "off"), SplitMode.entries.map { it.id })
        for (m in SplitMode.entries) assertEquals(m, SplitMode.fromId(m.id))
        assertEquals(SplitMode.AUTO, SplitMode.fromId(null))
        assertEquals(SplitMode.AUTO, SplitMode.fromId("sideways"))
    }

    @Test fun eachHalfIsAThumbsReachAndTheGapNeverCloses() {
        for (gap in SplitGap.entries) {
            assertEquals(gap.halfMaxDp, SplitSizing.halfDp(1268f, gap), 0.01f, "$gap: a big tablet, halves at most a thumb's reach")
            assertEquals(176f, SplitSizing.halfDp(400f, gap), 0.01f, "$gap: never under 200 dp unless the 48 dp gap would close")
            for (w in listOf(400f, 444f, 500f, 600f, 667f, 673f, 700f, 765f, 840f, 1280f)) {
                val half = SplitSizing.halfDp(w, gap)
                assertTrue(w - 2 * half >= SplitSizing.MIN_GAP_DP - 0.01f, "$gap at $w dp: the gap never closes")
                assertTrue(half <= gap.halfMaxDp && (half >= SplitSizing.HALF_MIN_DP || w < 2 * SplitSizing.HALF_MIN_DP + SplitSizing.MIN_GAP_DP), "$gap at $w dp: $half")
            }
        }
        // deliberately changed after 0.1.12: the default is Medium, each half 41 % of the width (it was 36 %, now Wide)
        assertEquals(SplitSizing.halfDp(666.67f, SplitGap.MEDIUM), SplitSizing.halfDp(666.67f), "the default is Medium")
        assertEquals(BigScreen.rowBoost(600f), SplitSizing.rowBoost(840f), 0.0001f, "keys as tall as on the 600 dp centred keyboard")
        for (gap in listOf(SplitGap.MEDIUM, SplitGap.WIDE)) assertEquals(BigScreen.rowBoost(600f), SplitSizing.rowBoost(840f, gap), 0.0001f, "$gap at 840 dp: 300 dp halves")
        assertEquals(BigScreen.rowBoost(680f), SplitSizing.rowBoost(840f, SplitGap.NARROW), 0.0001f, "Narrow at 840 dp: 340 dp halves")
    }

    /**
     * "Space between the halves" on the screens the owner and the docs use: each half's share of the width and the gap's.
     * The Tecno Phantom V Fold2's inner screen upright (667 dp) and sideways (765 dp), and a 10 in tablet sideways (Pixel
     * Tablet, 1280 dp), where the halves stop at a thumb's reach: 300 dp, or 340 dp for Narrow. And 724 dp, the unfolded
     * phone upright of the owner's screenshot (2172 px at 480 dpi), where Narrow must be clearly narrower than Medium.
     */
    @Test fun theSpaceBetweenTheHalvesAtEachSize() {
        fun half(w: Float, gap: SplitGap) = SplitSizing.halfDp(w, gap)
        // upright, 667 dp: 44 %, 41 %, 36 %; the gap 12 %, 18 %, 28 %
        assertEquals(293.3f, half(666.67f, SplitGap.NARROW), 0.1f)
        assertEquals(273.3f, half(666.67f, SplitGap.MEDIUM), 0.1f)
        assertEquals(240.0f, half(666.67f, SplitGap.WIDE), 0.1f)
        assertEquals(0.12f, (666.67f - 2 * half(666.67f, SplitGap.NARROW)) / 666.67f, 0.001f)
        assertEquals(0.18f, (666.67f - 2 * half(666.67f, SplitGap.MEDIUM)) / 666.67f, 0.001f)
        assertEquals(0.28f, (666.67f - 2 * half(666.67f, SplitGap.WIDE)) / 666.67f, 0.001f)
        // the owner's screen upright, 724 dp: Narrow 44 % (318.6 dp, gap 87 dp, 12 %), Medium 41 % (296.8 dp, gap 18 %),
        // Wide 36 % (260.6 dp, gap 28 %); Narrow's own 340 dp cap keeps it clear of Medium
        assertEquals(318.6f, half(724f, SplitGap.NARROW), 0.1f)
        assertEquals(296.8f, half(724f, SplitGap.MEDIUM), 0.1f)
        assertEquals(260.6f, half(724f, SplitGap.WIDE), 0.1f)
        assertEquals(0.12f, (724f - 2 * half(724f, SplitGap.NARROW)) / 724f, 0.001f)
        assertEquals(0.18f, (724f - 2 * half(724f, SplitGap.MEDIUM)) / 724f, 0.001f)
        assertTrue(half(724f, SplitGap.NARROW) - half(724f, SplitGap.MEDIUM) > 20f, "Narrow is clearly different from Medium at 724 dp")
        // sideways, 765 dp: Narrow 44 % (336.7 dp, gap 92 dp, 12 %), Medium at the 300 dp cap (gap 165 dp, 22 %), Wide 36 %
        assertEquals(336.7f, half(765.33f, SplitGap.NARROW), 0.1f)
        assertEquals(300f, half(765.33f, SplitGap.MEDIUM), 0.01f)
        assertEquals(275.5f, half(765.33f, SplitGap.WIDE), 0.1f)
        // a 10 in tablet sideways, 1280 dp: Medium and Wide 300 dp (a 680 dp gap), Narrow 340 dp (a 600 dp gap)
        assertEquals(340f, half(1280f, SplitGap.NARROW), 0.01f, "Narrow on a 10 in tablet")
        for (gap in listOf(SplitGap.MEDIUM, SplitGap.WIDE)) assertEquals(300f, half(1280f, gap), 0.01f, "$gap on a 10 in tablet")
        // the Tecno at the largest display size, 444 dp: all three are the 48 dp gap's 198 dp halves
        for (gap in SplitGap.entries) assertEquals(198f, half(444f, gap), 0.01f, "$gap at 444 dp")
        // the order holds everywhere: a narrower gap never gives smaller halves
        for (w in 400..1400 step 7) {
            val wf = w.toFloat()
            assertTrue(half(wf, SplitGap.NARROW) >= half(wf, SplitGap.MEDIUM) && half(wf, SplitGap.MEDIUM) >= half(wf, SplitGap.WIDE), "$w dp")
        }
    }

    /** Wide is exactly the split keyboard of 0.1.11 and 0.1.12: the same half widths and row heights. */
    @Test fun wideIsExactlyTheHalvesOf0111() {
        // the sizing of 0.1.11, copied as it was (SplitSizing.halfDp and rowBoost, HALF_SHARE = 0.36f)
        fun halfDp0111(usableDp: Float): Float = minOf((usableDp * 0.36f).coerceIn(200f, 300f), (usableDp - 48f) * 0.5f).coerceAtLeast(0f)
        fun rowBoost0111(availableDp: Float): Float = BigScreen.rowBoost(2f * halfDp0111(availableDp))
        var w = 0f
        while (w <= 2000f) {
            assertEquals(halfDp0111(w), SplitSizing.halfDp(w, SplitGap.WIDE), "at $w dp")
            assertEquals(rowBoost0111(w), SplitSizing.rowBoost(w, SplitGap.WIDE), "at $w dp")
            assertEquals(halfDp0111(w) * 2.625f, SplitSizing.halfPx(w * 2.625f, 2.625f, SplitGap.WIDE), 0.001f, "at $w dp, in px")
            w += 0.37f
        }
    }

    @Test fun theSpaceBetweenTheHalvesHasStableIdsAndUnknownMeansMedium() {
        assertEquals(listOf("narrow", "medium", "wide"), SplitGap.entries.map { it.id })
        for (g in SplitGap.entries) assertEquals(g, SplitGap.fromId(g.id))
        assertEquals(SplitGap.MEDIUM, SplitGap.DEFAULT)
        assertEquals(SplitGap.MEDIUM, SplitGap.fromId(null))
        assertEquals(SplitGap.MEDIUM, SplitGap.fromId("huge"))
        assertEquals(listOf(0.44f, 0.41f, 0.36f), SplitGap.entries.map { it.halfShare })
        assertEquals(listOf(340f, 300f, 300f), SplitGap.entries.map { it.halfMaxDp }, "only Narrow's halves may pass 300 dp")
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

    @Test fun flickPadsStayWholeLikeANumberPad() {
        for (voice in listOf(false, true)) for (language in listOf(true, false)) {
            val pad = page("ja_12key", LayerKind.LETTERS, voice = voice, language = language)
            assertTrue(pad.flick)
            assertFalse(SplitLayouts.splits(pad))
            assertNull(SplitLayouts.build(pad, repeatMiddle = true))
            assertNull(SplitLayouts.build(pad, repeatMiddle = false))
        }
        // its symbols pages and every other layout split as before
        assertNotNull(SplitLayouts.build(page("ja_12key", LayerKind.SYMBOLS1), repeatMiddle = true))
        assertNotNull(SplitLayouts.build(page("ja_romaji", LayerKind.LETTERS), repeatMiddle = true))
        assertTrue(repo.languageIds.filter { it != "ja_12key" }.none { page(it, LayerKind.LETTERS).flick })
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

    /**
     * Every space between the halves, on the unfolded screen upright (667 and 724 dp), sideways (765 and 840 dp) and on a 10 in
     * tablet sideways (1280 dp, where Narrow's halves are 340 dp and the others' 300): the halves are against
     * the edges, every key types where it is drawn, a thumb that overshoots into the gap still types the last key of its half
     * (half a key at most, and never more than a third of the gap from each side), and the middle third of the gap is empty.
     */
    @Test fun everySpaceBetweenTheHalvesKeepsTheReachAndAnEmptyMiddle() {
        val pages = listOf(page("en_qwerty", LayerKind.LETTERS), page("en_qwerty", LayerKind.LETTERS, numberRow = true), page("en_qwerty", LayerKind.SYMBOLS1))
        for (gap in SplitGap.entries) for (widthDp in listOf(666.67f, 724f, 765.33f, 840f, 1280f)) for (p in pages) {
            val w = widthDp * density
            val s = SplitLayouts.build(p, true)!!
            val half = SplitSizing.halfPx(w - 2 * padH, density, gap)
            val u = half / s.maxHalf
            val g = KeyboardGeometry().also { it.layoutSplit(s, w, 0f, w, rowH, hGap, 10f, padH, 8f, u, u * SplitSizing.REACH_KEYS) }
            val what = "$gap at $widthDp dp, ${p.id}"
            var k = 0
            for ((r, rowDef) in s.layout.rows.withIndex()) {
                val first = k
                val leftCount = rowDef.keys.take(s.rightFrom[r]).count { it.type != KeyType.GAP }
                val count = rowDef.keys.count { it.type != KeyType.GAP }
                for (j in 0 until count) {
                    val i = first + j
                    if (j < leftCount) assertTrue(g.left[i] >= padH - 0.5f && g.right[i] <= padH + half + 0.5f, "$what: key $i on the left half")
                    else assertTrue(g.left[i] >= w - padH - half - 0.5f && g.right[i] <= w - padH + 0.5f, "$what: key $i on the right half")
                    assertEquals(i, g.keyAt(g.centerX(i), g.centerY(i)), "$what: key $i")
                }
                if (leftCount in 1 until count) {
                    val lastLeft = first + leftCount - 1
                    val y = g.centerY(lastLeft)
                    val gapL = g.right[lastLeft] + hGap / 2
                    val gapR = g.left[lastLeft + 1] - hGap / 2
                    val into = minOf(u * SplitSizing.REACH_KEYS, (gapR - gapL) * SplitSizing.REACH_MAX_GAP_SHARE)
                    assertTrue(gapR - gapL >= (SplitSizing.MIN_GAP_DP - 1f) * density, "$what row $r: a gap of ${(gapR - gapL) / density} dp")
                    assertEquals(lastLeft, g.keyAt(gapL + into - 2f, y), "$what row $r: an overshoot to the right still types the left key")
                    assertEquals(lastLeft + 1, g.keyAt(gapR - into + 2f, y), "$what row $r: and to the left the right key")
                    for (x in listOf(gapL + into + 2f, (gapL + gapR) / 2, gapR - into - 2f)) assertEquals(-1, g.keyAt(x, y), "$what row $r: the middle of the gap is empty at $x")
                }
                k += count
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
