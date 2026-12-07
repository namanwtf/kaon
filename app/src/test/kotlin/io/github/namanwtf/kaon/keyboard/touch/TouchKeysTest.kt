package io.github.namanwtf.kaon.keyboard.touch

import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.LayerKind
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouchKeysTest {
    private val outer = TouchReplay.outer()
    private val g = outer.geometry
    private val layout = outer.layout

    private fun key(c: Char) = outer.indexOf.getValue(c)

    /** Every point of a fine grid over the keyboard (and a little beyond it). */
    private inline fun grid(step: Float = 3f, action: (Float, Float) -> Unit) {
        val w = g.areaWidth
        val h = g.bottom[g.keyCount - 1] + 20f
        var y = -10f
        while (y < h) {
            var x = -10f
            while (x < w + 10f) {
                action(x, y)
                x += step
            }
            y += step
        }
    }

    private fun trained(biasX: Float, biasY: Float, words: Int = 3000, model: TouchModel = TouchModel { 20000L }): TouchKeys {
        val t = TouchKeys(model)
        TouchReplay.type(outer, t, TouchReplay.Typist("t", biasX, biasY, seed = 5), TouchReplay.training(), Random(5), learn = true, maxWords = words)
        return t
    }

    /** Types [word] with taps at the key centres moved by ([dx], [dy]) key units; returns the keys pressed. */
    private fun tapWord(t: TouchKeys, word: String, dx: Float = 0.2f, dy: Float = 0.2f): String {
        val sb = StringBuilder()
        for (c in word) {
            val k = key(c)
            val x = g.centerX(k) + dx * g.keyWidth(k)
            val y = g.centerY(k) + dy * g.keyHeight(k)
            val hit = t.keyAt(x, y)
            sb.append(layout.keys[hit].text)
            t.onTap(hit, x, y)
        }
        return sb.toString()
    }

    @Test
    fun withNothingLearnedEveryTouchGoesWhereItAlwaysWent() {
        val t = TouchKeys(TouchModel { 20000L })
        t.bind(layout, g, outer.areaWidthDp)
        grid { x, y -> assertEquals(g.keyAt(x, y), t.keyAt(x, y), "($x, $y)") }
    }

    @Test
    fun switchedOffItIsTheKeyboardOfBeforeAndLearnsNothing() {
        val t = trained(0.25f, 0.25f)
        t.enabled = false
        grid { x, y -> assertEquals(g.keyAt(x, y), t.keyAt(x, y), "($x, $y)") }
        val model = TouchModel { 20000L }
        val off = TouchKeys(model)
        off.bind(layout, g, outer.areaWidthDp)
        off.enabled = false
        off.recording = true
        tapWord(off, "hello")
        off.onWordEnded("hello", true, true)
        off.onInputFinished()
        assertTrue(model.isEmpty)
    }

    @Test
    fun otherPagesAreNeverChanged() {
        val t = trained(0.25f, 0.25f)
        val symbols = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false)
        val sg = KeyboardGeometry()
        sg.layout(symbols, g.areaWidth, 0f, g.areaWidth, g.rowHeight, 13f, 13f, 6.5f, 10f)
        t.bind(symbols, sg, outer.areaWidthDp)
        assertNull(t.currentProfile)
        var y = 0f
        while (y < sg.rowHeight * symbols.rows.size) {
            var x = 0f
            while (x < g.areaWidth) { assertEquals(sg.keyAt(x, y), t.keyAt(x, y)); x += 5f }
            y += 5f
        }
    }

    @Test
    fun noKeyIsEverLostAndOnlyBoundariesBetweenLettersMove() {
        // the most extreme user the model allows: every tap far low and right (the averages are capped)
        val t = trained(0.9f, 0.9f, words = 4000)
        for (i in 0 until g.keyCount) {
            // the middle half of every key (each way) types that key
            for (fx in floatArrayOf(-0.24f, 0f, 0.24f)) for (fy in floatArrayOf(-0.24f, 0f, 0.24f)) {
                val x = g.centerX(i) + fx * g.keyWidth(i)
                val y = g.centerY(i) + fy * g.keyHeight(i)
                assertEquals(i, t.keyAt(x, y), "key ${layout.keys[i].label} at ($fx, $fy)")
            }
        }
        // a touch that the keyboard gives to a key that is not a letter (space, shift, delete) still goes there, and a letter is
        // never given to such a touch
        grid { x, y ->
            val k0 = g.keyAt(x, y)
            val k = t.keyAt(x, y)
            if (k0 >= 0 && layout.keys[k0].type != KeyType.LETTER) assertEquals(k0, k)
            if (k >= 0 && layout.keys[k].type != KeyType.LETTER) assertEquals(k0, k)
        }
    }

    @Test
    fun aBoundaryMovesAtMostAQuarterOfAKey() {
        val t = trained(0.9f, 0.9f, words = 4000)
        grid(2f) { x, y ->
            val k = t.keyAt(x, y)
            val k0 = g.keyAt(x, y)
            if (k != k0) {
                // the point is within a quarter key (and the gap) of the boundary of the key the keyboard gave it to
                val dx = minOf(Math.abs(x - g.left[k0]), Math.abs(x - g.right[k0]))
                val dy = minOf(Math.abs(y - g.top[k0]), Math.abs(y - g.bottom[k0]))
                val near = (dx <= 0.25f * g.keyWidth(k0) + 14f) || (dy <= 0.25f * g.keyHeight(k0) + 14f) ||
                    x < g.left[k0] || x > g.right[k0] || y < g.top[k0] || y > g.bottom[k0]
                assertTrue(near, "($x, $y) moved from ${layout.keys[k0].label} to ${layout.keys[k].label}")
            }
        }
    }

    @Test
    fun aWordIsLearnedOnlyWhenItWentInAsTypedAndWasNotBackspaced() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true

        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        assertTrue(model.isEmpty, "not yet: the user may still backspace into it")
        t.onDelete() // backspace right after the word
        tapWord(t, "world")
        t.onWordEnded("world", asTyped = true, known = true)
        tapWord(t, "a")
        assertEquals(5f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL), "only 'world' (5 taps) was learned")
        t.onWordEnded("a", asTyped = false, known = true)

        // auto-corrected: nothing
        tapWord(t, "teh")
        t.onWordEnded("teh", asTyped = false, known = true)
        tapWord(t, "b")
        assertEquals(5f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL))
        t.onWordEnded("b", asTyped = false, known = true)

        // a backspace inside the word: nothing
        tapWord(t, "helo")
        t.onDelete()
        tapWord(t, "o")
        t.onWordEnded("hello", asTyped = true, known = true)
        tapWord(t, "x")
        assertEquals(5f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL))

        // taps that do not spell the word that went in (a letter from a popup, a slide): nothing
        t.onWordEnded("x", asTyped = true, known = true)
        tapWord(t, "caf")
        t.onWordEnded("café", asTyped = true, known = true)
        t.onInputFinished()
        assertEquals(6f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL), "'x' was learned when the next word began; 'café' was not")

        // an apostrophe typed with its own key is fine: the letters spell the word
        tapWord(t, "dont")
        t.onWordEnded("don't", asTyped = true, known = true)
        t.onInputFinished()
        assertEquals(10f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL))
    }

    @Test
    fun nothingIsKeptWhereTapsMustNotBeRecorded() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = false
        tapWord(t, "secret")
        t.onWordEnded("secret", asTyped = true, known = true)
        tapWord(t, "x")
        t.onInputFinished()
        assertTrue(model.isEmpty)
        // a word typed while recording, then the field turns private before it is confirmed: dropped
        t.recording = true
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.recording = false
        t.onInputFinished()
        assertTrue(model.isEmpty)
    }

    @Test
    fun nothingIsLearnedBeforeTheStoredModelIsRead() {
        val model = TouchModel { 20000L }
        var ready = false
        val t = TouchKeys(model, ready = { ready })
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onInputFinished()
        assertTrue(model.isEmpty)
        ready = true
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onInputFinished()
        assertFalse(model.isEmpty)
    }

    @Test
    fun aVariantOfTheKeyboardHasItsOwnModel() {
        val t = TouchKeys(TouchModel { 20000L })
        t.bind(layout, g, 411f)
        assertEquals("en_qwerty|w416", t.currentProfile)
        t.bind(layout, g, 411f, variant = "split")
        assertEquals("en_qwerty|split|w416", t.currentProfile)
        t.bind(layout, g, 600f)
        assertEquals("en_qwerty|w608", t.currentProfile)
        t.bind(layout, g, 0.8f * 411f) // one-handed
        assertEquals("en_qwerty|w336", t.currentProfile)
    }

    @Test
    fun keysWithASpaceBetweenThemKeepTheirBoundary() {
        // a split row: "a s d" and "f g h" with a wide spacer between them
        val l = io.github.namanwtf.kaon.keyboard.LayoutParser.parse(
            "xx_split", "name: T\nlocale: en\n---\nq w e {gap:3} r t y\na s d {gap:3} f g h\nz x c {gap:3} v b n\n",
        )
        val sg = KeyboardGeometry()
        sg.layout(l, 1000f, 0f, 1000f, 100f, 10f, 10f, 5f, 0f)
        val model = TouchModel { 20000L }
        val p = model.profile(TouchKeys.profileNameFor("xx_split", 400f))
        for (c in "qwertyasdfghzxcvbn") repeat(200) { model.learn(p, c.toString(), -0.4f, 0f) } // everything far to the left
        val t = TouchKeys(model)
        t.bind(l, sg, 400f)
        val e = l.keys.indexOfFirst { it.text == "e" }
        val r = l.keys.indexOfFirst { it.text == "r" }
        val boundary = sg.hitRightOf(e)
        assertEquals(e, t.keyAt(boundary - 1f, sg.centerY(e)), "the boundary across the split does not move")
        assertEquals(r, t.keyAt(boundary + 1f, sg.centerY(e)))
        // while the one between touching keys does
        val w = l.keys.indexOfFirst { it.text == "w" }
        assertEquals(e, t.keyAt(sg.hitRightOf(w) - 2f, sg.centerY(w)))
    }

    @Test
    fun theModelSurvivesASaveAndALoadAndRefusesDamage() {
        val t = trained(0.2f, 0.2f, words = 500)
        val model = TouchModel { 20000L }
        TouchReplay.type(outer, TouchKeys(model), TouchReplay.Typist("t", 0.2f, 0.2f, seed = 5), TouchReplay.training(), Random(5), learn = true, maxWords = 500)
        val copy = TouchModel { 20000L }
        copy.load(model.serialize())
        val a = TouchKeys(model).also { it.bind(layout, g, outer.areaWidthDp) }
        val b = TouchKeys(copy).also { it.bind(layout, g, outer.areaWidthDp) }
        grid(4f) { x, y -> assertEquals(a.keyAt(x, y), b.keyAt(x, y)) }
        assertEquals(model.profileNames, copy.profileNames)
        // the file holds no text: a header, the profile's name, and numbers per letter key
        val text = String(model.serialize(), Charsets.UTF_8)
        assertTrue(text.startsWith(TouchModel.HEADER))
        assertTrue(text.lines().drop(1).filter { it.isNotEmpty() }.all { it.startsWith("P\t") || it.startsWith("G\t") || it.startsWith("K\t") })
        // damaged numbers are brought back into bounds, a foreign file is refused and changes nothing
        copy.load((TouchModel.HEADER + "\nP\ten_qwerty|w416\t20000\nG\t1e30\tNaN\t5\t9\t9\nK\ta\t50\t99\t-99\t1\t1\nK\tb\tx\n").toByteArray())
        val bounded = TouchKeys(copy).also { it.bind(layout, g, outer.areaWidthDp) }
        for (i in 0 until g.keyCount) assertEquals(i, bounded.keyAt(g.centerX(i), g.centerY(i)))
        val before = copy.profileNames
        runCatching { copy.load("hello".toByteArray()) }
        assertEquals(before, copy.profileNames)
        assertNotNull(t.currentProfile)
    }

    @Test
    fun oldLearningFadesAndTheProfilesAreCapped() {
        var day = 20000L
        val model = TouchModel { day }
        val p = model.profile("a|w416")
        repeat(100) { model.learn(p, "a", 0.3f, 0.3f) }
        assertEquals(100f, p.weightOf(TouchModel.GLOBAL), 0.01f)
        day += 60
        model.find("a|w416")
        assertEquals(50f, p.weightOf(TouchModel.GLOBAL), 0.5f, "half after 60 days unused")
        // deliberate change at the split keyboard's wiring: the cap went from 12 to 24 (profiles are per key arrangement too)
        for (i in 0 until TouchModel.MAX_PROFILES) model.profile("l$i|w416")
        assertEquals(TouchModel.MAX_PROFILES, model.profileNames.size)
        // a key keeps adapting, slowly: its weight is capped
        val q = model.profile("b|w416")
        repeat(1000) { model.learn(q, "a", 0.1f, 0f) }
        assertEquals(TouchModel.MAX_WEIGHT, q.weightOf(q.slotOf("a")), 0.01f)
    }

    @Test
    fun aSlipLeftInTheTextIsNotLearned() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        // auto-correction off: "hrllo" went in as typed, but it is not a word
        tapWord(t, "hrllo")
        t.onWordEnded("hrllo", asTyped = true, known = false)
        tapWord(t, "x")
        t.onWordEnded("x", asTyped = true, known = true)
        assertTrue(model.isEmpty, "the slip taught nothing")
        t.onInputFinished()
        assertEquals(1f, model.find("en_qwerty|w416")!!.weightOf(TouchModel.GLOBAL), "the real word did")
    }

    @Test
    fun aWordReplacedLaterIsNotLearned() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        // "tesy" went in as typed; the user taps back into it (the cursor moved: the typing logic reports a change elsewhere,
        // see InputLogicTouchHooksTest) and picks "test" for the reopened word
        tapWord(t, "tesy")
        t.onWordEnded("tesy", asTyped = true, known = true)
        t.onDelete()
        t.onWordEnded("tesy", asTyped = false, known = false)
        tapWord(t, "a")
        t.onInputFinished()
        assertTrue(model.isEmpty, "neither the replaced word nor the unfinished one")
        // the cursor moved, an undo, the emoji panel's backspace: the keyboard reports them as onDelete
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onDelete()
        t.onInputFinished()
        assertTrue(model.isEmpty)
    }

    @Test
    fun aWordTypedAcrossAFoldIsNotLearned() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        val inner = TouchReplay.inner()
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        tapWord(t, "hel")
        t.bind(inner.layout, inner.geometry, inner.areaWidthDp) // unfolded in the middle of the word
        for (c in "lo") {
            val k = inner.indexOf.getValue(c)
            t.onTap(k, inner.geometry.centerX(k), inner.geometry.centerY(k))
        }
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onInputFinished()
        assertTrue(model.isEmpty, "taps of two keyboards are not filed under either")
    }

    @Test
    fun theKeyboardUsedMostIsKeptWhenOthersComeAndGo() {
        var day = 20000L
        val model = TouchModel { day }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onInputFinished()
        for (i in 0 until TouchModel.MAX_PROFILES + 3) {
            // one word on another width, then typing on the outer screen again
            model.learn(model.profile("en_qwerty|w${1000 + 16 * i}"), "a", 0f, 0f)
            tapWord(t, "hello")
            t.onWordEnded("hello", asTyped = true, known = true)
            t.onInputFinished()
            day++
        }
        assertTrue("en_qwerty|w416" in model.profileNames, "${model.profileNames}")
        assertEquals(5L * (TouchModel.MAX_PROFILES + 4), model.find("en_qwerty|w416")!!.taps, "never dropped and made again")
        assertEquals(TouchModel.MAX_PROFILES, model.profileNames.size)
        // and finding it (the keyboard reading its numbers) counts as using it too
        val m = TouchModel { day }
        m.profile("keep|w416")
        for (i in 0 until TouchModel.MAX_PROFILES + 2) {
            m.profile("other$i|w416")
            m.find("keep|w416")
        }
        assertTrue("keep|w416" in m.profileNames)
    }

    @Test
    fun theTapCountIsNotCappedAndTheFileDoesNotTellTheOrderOfLetters() {
        val model = TouchModel { 20000L }
        val p = model.profile("en_qwerty|w416")
        repeat(500) { model.learn(p, "z", 0f, 0f) }
        model.learn(p, "a", 0f, 0f)
        model.learn(p, "m", 0f, 0f)
        assertEquals(502L, model.totalTaps, "every tap counts, past the weight cap")
        val text = String(model.serialize(), Charsets.UTF_8)
        assertEquals(listOf("a", "m", "z"), text.lines().filter { it.startsWith("K\t") }.map { it.split('\t')[1] }, "alphabetical, not first typed")
        val copy = TouchModel { 20000L }
        copy.load(model.serialize())
        assertEquals(502L, copy.totalTaps)
        // a file of the first test builds kept no count: the taps the keys' weights hold, so the settings do not say
        // "nothing learned" while edges are moved
        copy.load(
            (TouchModel.HEADER + "\nP\ten_qwerty|w416\t20000\nG\t40\t0\t0.1\t0.04\t0.04\nK\ta\t25.5\t0\t0.1\t0.04\t0.04\n" +
                "K\tb\t14\t0\t0.1\t0.04\t0.04\n").toByteArray(),
        )
        assertEquals(40L, copy.totalTaps)
        assertEquals(listOf("en_qwerty|w416"), copy.profileNames)
    }

    @Test
    fun savingDoesNotHoldTheModelWhileItFormats() {
        val model = TouchModel { 20000L }
        val p = model.profile("en_qwerty|w416")
        for (c in "abcdefghijklmnopqrstuvwxyz") repeat(20) { model.learn(p, c.toString(), 0.1f, 0.1f) }
        val bytes = model.serialize()
        // what was written is what was there when it was copied: learning after it changes nothing in it
        model.learn(p, "a", 0.9f, 0.9f)
        val copy = TouchModel { 20000L }
        copy.load(bytes)
        assertEquals(26 * 20L, copy.totalTaps)
    }

    @Test
    fun aTapNeverWaitsForASave() {
        // a save that is formatting the file (blocked here until the test lets it go) holds neither the store's lock nor the
        // model's: the keyboard can still learn a word and ask for the next save
        val formatting = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val written = java.util.concurrent.CountDownLatch(1)
        val dir = PredictionTestSupport.tempDir()
        val store = TouchModelStore(
            dir, PredictionTestSupport.ManualScheduler(),
            writeBytes = { f, b -> TouchModelStore.writeAtomically(f, b); written.countDown() },
            format = { snap ->
                formatting.countDown()
                release.await(20, java.util.concurrent.TimeUnit.SECONDS)
                TouchModel.format(snap)
            },
        )
        store.loadNow()
        val p = store.model.profile("en_qwerty|w416")
        store.model.learn(p, "a", 0.1f, 0.1f)
        store.changed()
        val saver = Thread { store.saveNow() }.apply { start() }
        try {
            assertTrue(formatting.await(20, java.util.concurrent.TimeUnit.SECONDS), "the save is formatting")
            val tap = Thread {
                store.model.learn(store.model.profile("en_qwerty|w416"), "b", 0.1f, 0.1f)
                store.changed()
            }.apply { start() }
            tap.join(10_000)
            assertFalse(tap.isAlive, "the tap learned and asked for a save while the other save was formatting")
        } finally {
            release.countDown()
            saver.join(20_000)
        }
        assertTrue(written.await(20, java.util.concurrent.TimeUnit.SECONDS))
        val back = TouchModel { 20000L }
        back.load(File(dir, TouchModelStore.FILE_NAME).readBytes())
        assertEquals(1L, back.totalTaps, "the file holds what was copied before the second tap")
    }

    @Test
    fun aResetDropsTheWordsKeptForLearning() {
        val store = TouchModelStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
        store.loadNow()
        val t = TouchKeys(store.model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        // a word finished before "Reset how you type" (or clear everything learned) is not learned after it
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        store.reset()
        tapWord(t, "wor") // the next word begins: the staged word would be learned now
        assertEquals(0L, store.model.totalTaps)
        // nor is a word half typed when the reset came
        store.reset()
        tapWord(t, "ld")
        t.onWordEnded("world", asTyped = true, known = true)
        t.onInputFinished()
        assertEquals(0L, store.model.totalTaps)
        // what is typed after the reset is learned as usual
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onInputFinished()
        assertEquals(5L, store.model.totalTaps)
    }

    @Test
    fun theLastWordOfAMessageIsLearnedWhenItIsSent() {
        val model = TouchModel { 20000L }
        val t = TouchKeys(model)
        t.bind(layout, g, outer.areaWidthDp)
        t.recording = true
        tapWord(t, "hello")
        t.onWordEnded("hello", asTyped = true, known = true)
        t.onTextEnded() // Send
        t.onDelete() // the chat app empties the field
        assertEquals(5L, model.totalTaps)
        t.onTextEnded() // nothing staged: nothing more
        assertEquals(5L, model.totalTaps)
    }

    @Test
    fun aTouchAllocatesNothing() {
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val model = TouchModel { 20000L }
        val t = trained(0.2f, 0.2f, words = 300, model = model)
        t.recording = true
        val xs = FloatArray(200) { g.centerX(key("hello"[it % 5])) + (it % 7 - 3) * 4f }
        val ys = FloatArray(200) { g.centerY(key("hello"[it % 5])) + (it % 5 - 2) * 4f }
        val word = "hello"
        fun round() {
            for (i in 0 until 200) {
                // every word is learned when the next begins, so the model changes and the keys are read again (refresh)
                val k = t.keyAt(xs[i], ys[i])
                t.onTap(k, xs[i], ys[i])
                if (i % 5 == 4) t.onWordEnded(word, asTyped = true, known = true)
            }
        }
        repeat(50) { round() } // warm up
        val id = Thread.currentThread().id
        val taps = model.totalTaps
        val before = bean.getThreadAllocatedBytes(id)
        round()
        val used = bean.getThreadAllocatedBytes(id) - before
        assertTrue(used < 1024, "a round of 200 touches allocated $used bytes")
        assertTrue(model.totalTaps >= taps + 190, "the round learned (${model.totalTaps - taps} taps), so learning and reading again were measured")
    }

    @Test
    fun theStoreSavesLaterReadsInTheBackgroundAndResetsForGood() {
        val dir = PredictionTestSupport.tempDir()
        val scheduler = PredictionTestSupport.ManualScheduler()
        val store = TouchModelStore(dir, scheduler)
        store.load()
        assertFalse(store.loaded)
        scheduler.runAll()
        assertTrue(store.loaded)
        val p = store.model.profile("en_qwerty|w416")
        store.model.learn(p, "a", 0.2f, 0.1f)
        store.changed()
        store.changed()
        assertEquals(1, scheduler.scheduled.size, "one save, later, for many changes")
        assertFalse(File(dir, TouchModelStore.FILE_NAME).exists())
        scheduler.runAll()
        assertTrue(File(dir, TouchModelStore.FILE_NAME).isFile)

        val again = TouchModelStore(dir, PredictionTestSupport.ManualScheduler())
        again.loadNow()
        assertEquals(listOf("en_qwerty|w416"), again.model.profileNames)
        assertEquals(TouchModelStore.Summary(1, 1L), again.summary())

        again.reset()
        assertFalse(File(dir, TouchModelStore.FILE_NAME).exists())
        assertTrue(again.model.isEmpty)

        // bytes in, bytes out: the file can be written and read through other functions (encryption)
        val wrapped = TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), readBytes = { f -> f.readBytes().reversedArray() },
            writeBytes = { f, b -> TouchModelStore.writeAtomically(f, b.reversedArray()) })
        wrapped.loadNow()
        wrapped.model.learn(wrapped.model.profile("x|w416"), "a", 0f, 0f)
        wrapped.changed()
        wrapped.saveNow()
        assertFalse(String(File(dir, TouchModelStore.FILE_NAME).readBytes()).startsWith(TouchModel.HEADER))
        val back = TouchModelStore(dir, PredictionTestSupport.ManualScheduler(), readBytes = { f -> f.readBytes().reversedArray() })
        back.loadNow()
        assertEquals(listOf("x|w416"), back.model.profileNames)
    }

    @Test
    fun aKeyShownTwiceLearnsUnderItsOwnIdAndTheFileKeepsIt() {
        // "g" twice on one page (a split keyboard's left and right copy): ids as KeyboardView.touchKeyId gives them
        val l = io.github.namanwtf.kaon.keyboard.LayoutParser.parse("xx_twice", "name: T\nlocale: en\n---\nq w e r t y u i o p\na s d f g g h j k l\n")
        val ids = IntArray(l.keys.size) { it }
        val second = l.keys.indices.filter { l.keys[it].text == "g" }[1]
        ids[second] = 100 + l.keys.indices.first { l.keys[it].text == "g" }
        val keyId: (Int) -> Int = { ids[it] }
        assertEquals("g", TouchKeys.slotNameFor(l, l.keys.indices.first { l.keys[it].text == "g" }, keyId))
        assertEquals("g#${ids[second]}", TouchKeys.slotNameFor(l, second, keyId))
        assertEquals("q", TouchKeys.slotNameFor(l, 0, keyId))
        // a whole page: every key by its label, as before
        for (i in layout.keys.indices) if (layout.keys[i].type == KeyType.LETTER) assertEquals(layout.keys[i].text, TouchKeys.slotNameFor(layout, i) { it })
        // the name survives a save and a load
        val model = TouchModel { 20000L }
        val p = model.profile("xx_twice|split-repeat.0000abcd|w848")
        repeat(3) { model.learn(p, "g#${ids[second]}", -0.2f, 0f) }
        val copy = TouchModel { 20000L }
        copy.load(model.serialize())
        val q = assertNotNull(copy.find("xx_twice|split-repeat.0000abcd|w848"))
        assertEquals(3f, q.weightOf(q.slotOf("g#${ids[second]}")), 0.01f)
        assertEquals(-1, q.slotOf("g"))
    }

    @Test
    fun theSettingsCountOneKeyboardPerLayoutAndWidthWhateverItsVariants() {
        assertEquals("en_qwerty|w848", TouchKeys.keyboardOf("en_qwerty|split-repeat.1a2b3c4d|w848"))
        assertEquals("en_qwerty|w416", TouchKeys.keyboardOf("en_qwerty|w416"))
        val store = TouchModelStore(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
        store.loadNow()
        for (name in listOf("en_qwerty|full.00000001|w848", "en_qwerty|split-repeat.00000002|w848", "en_qwerty|full.00000003|w848",
            "en_qwerty|full.00000001|w416", "de_qwertz|full.00000004|w416")) store.model.learn(store.model.profile(name), "a", 0f, 0f)
        assertEquals(TouchModelStore.Summary(3, 5L), store.summary())
    }

    @Test
    fun onASplitKeyboardWithANarrowGapNoLearnedEdgeCrossesOrEntersIt() {
        // the split page with halves so wide that the gap is less than half a key: the keys either side of it would count as
        // touching without the halves being told apart
        val base = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
        val split = assertNotNull(io.github.namanwtf.kaon.keyboard.SplitLayouts.build(base, repeatMiddle = true))
        val w = 1200f
        val unit = (w - 12f) / (2f * split.maxHalf + 0.3f)
        val sg = KeyboardGeometry()
        sg.layoutSplit(split, w, 0f, w, 150f, 10f, 10f, 6f, 8f, unit, unit * io.github.namanwtf.kaon.keyboard.SplitSizing.REACH_KEYS)
        val l = split.layout
        val keyId: (Int) -> Int = { i -> if (split.second[i]) base.keys.size + split.source[i] else split.source[i] }
        val plain = TouchKeys(TouchModel { 20000L }).also { it.bind(l, sg, w, "split-repeat.test", keyId) }
        for (dy in listOf(0.4f, -0.4f)) {
            val model = TouchModel { 20000L }
            val t = TouchKeys(model)
            t.bind(l, sg, w, "split-repeat.test", keyId)
            val p = model.profile(assertNotNull(t.currentProfile))
            for (i in l.keys.indices) if (l.keys[i].type == KeyType.LETTER) {
                // every key leans hard towards the middle, and up or down
                val slot = TouchKeys.slotNameFor(l, i, keyId)
                repeat(200) { model.learn(p, slot, if (sg.onRightHalf(i)) -0.4f else 0.4f, dy) }
            }
            var changed = 0
            var y = 0f
            while (y < sg.bottom[sg.keyCount - 1] + 10f) {
                var x = 0f
                while (x < w) {
                    val k0 = plain.keyAt(x, y)
                    val k = t.keyAt(x, y)
                    if (k0 < 0) assertEquals(-1, k, "($x, $y) is in the empty middle")
                    else {
                        if (k != k0) changed++
                        assertEquals(sg.onRightHalf(k0), sg.onRightHalf(k), "($x, $y): ${l.keys[k0].text} -> ${l.keys[k].text} across the gap")
                        val own = sg.keyAt(x, sg.centerY(k))
                        assertTrue(own >= 0 && sg.onRightHalf(own) == sg.onRightHalf(k), "($x, $y): ${l.keys[k].text} beyond its row's reach")
                    }
                    x += 2f
                }
                y += 2f
            }
            assertTrue(changed > 0)
        }
    }
}
